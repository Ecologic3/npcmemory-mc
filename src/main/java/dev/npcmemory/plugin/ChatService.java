package dev.npcmemory.plugin;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Conversation flow: player message -> memory lookup -> backend -> reply in chat -> memory write
 * -> summarize when the turn buffer grows. Entry points run on the main thread so player/world
 * state is read safely; backend calls are async; only the final chat line and whitelisted actions
 * touch the main thread.
 */
public final class ChatService {

    private static final int KEEP_TURNS = 20;
    private static final int RECENT_TURNS = 10;
    private static final int SUMMARY_BATCH = 20;
    private static final long CAP_NOTICE_MILLIS = 600_000L;
    private static final long ERROR_LOG_MILLIS = 300_000L;
    private static final long IDLE_MILLIS = 30L * 60_000L;
    private static final long IDLE_RETRY_MILLIS = 10L * 60_000L;
    private static final long LICENSE_TTL_MILLIS = 60L * 60_000L;
    private static final int MAX_TRACKED_KEYS = 4096;

    /** Safe snapshot of player state taken on the main thread. */
    private record PlayerSnapshot(UUID id, String name, String timeOfDay, String biome) {
    }

    private final NpcPlugin plugin;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> capNotice = new ConcurrentHashMap<>();
    private final Map<String, Long> errorLog = new ConcurrentHashMap<>();
    private final Set<String> summarizing = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> idleRetryAfter = new ConcurrentHashMap<>();
    private final AtomicBoolean authDisabled = new AtomicBoolean(false);
    private final AtomicBoolean licenseFetching = new AtomicBoolean(false);
    private final AtomicLong licenseGeneration = new AtomicLong();
    private volatile BrainClient.LicenseResult licenseInfo;
    private volatile long licenseFetchedAt;

    public ChatService(NpcPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean authDisabled() {
        return authDisabled.get();
    }

    public void resetAuth() {
        authDisabled.set(false);
        errorLog.clear();
        licenseGeneration.incrementAndGet();
        licenseInfo = null;
        licenseFetchedAt = 0L;
    }

    private void disableAuth(String reason) {
        if (authDisabled.compareAndSet(false, true)) {
            plugin.getLogger().severe(reason);
        }
    }

    // --- license cache (spec 2.3: GET /v1/license cached for 60 minutes) ------

    /** Refreshes the cached /v1/license info when due. Safe from any thread; never blocks. */
    public void refreshLicenseIfDue() {
        if (authDisabled.get()) return;
        NpcConfig cfg = plugin.npcConfig();
        if (cfg.licenseKey().isBlank()) return;
        BrainClient.LicenseResult cached = licenseInfo;
        long now = System.currentTimeMillis();
        if (cached != null && cached.status() == 200 && now - licenseFetchedAt < LICENSE_TTL_MILLIS) {
            return;
        }
        if (!licenseFetching.compareAndSet(false, true)) return;
        long gen = licenseGeneration.get();
        plugin.brain().license().whenComplete((res, err) -> {
            licenseFetching.set(false);
            if (!plugin.isEnabled() || gen != licenseGeneration.get()) return;
            if (res == null) {
                logThrottled("lic:", "License check failed (no response)");
            } else if (res.status() == 200) {
                licenseInfo = res;
                licenseFetchedAt = System.currentTimeMillis();
            } else if (res.status() == 401) {
                disableAuth("Backend rejected the license key (401). NPC chat disabled until /npc reload.");
            } else {
                logThrottled("lic:", "License check returned status " + res.status());
            }
        });
    }

    /** Keep the cached usage fresh from the remaining count returned by each chat call. */
    private void updateLicenseFromRemaining(int remaining) {
        BrainClient.LicenseResult cur = licenseInfo;
        if (remaining < 0 || cur == null || cur.status() != 200 || cur.linesLimit() <= 0) return;
        int used = Math.max(0, cur.linesLimit() - remaining);
        licenseInfo = new BrainClient.LicenseResult(200, used, cur.linesLimit(), cur.tier(), cur.resetAt());
    }

    public BrainClient.LicenseResult cachedLicense() {
        return licenseInfo;
    }

    public long licenseFetchedAt() {
        return licenseFetchedAt;
    }

    // --- entry points (main thread) ------------------------------------------

    /** From the chat listener (scheduled on the main thread). */
    public void onPlayerChat(Player player, String text) {
        if (authDisabled.get()) return;
        if (!player.isOnline()) return;
        NpcDef npc = plugin.npcConfig().nearestNpc(player.getLocation());
        if (npc == null) return;
        handleMessage(player, npc, text);
    }

    /** From the damage listener (main thread). */
    public void onHit(Player player, String npcId) {
        if (authDisabled.get()) return;
        if (!player.isOnline()) return;
        NpcDef npc = plugin.npcConfig().byId(npcId);
        if (npc == null) return;
        if (!inFlight.add(player.getUniqueId())) return;
        if (!plugin.playerLimiter().allow(player.getUniqueId().toString())) {
            inFlight.remove(player.getUniqueId());
            return;
        }
        PlayerSnapshot snap = snapshot(player);
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                plugin.memory().addWorldEvent(npc.id(), snap.name() + " hit " + npc.name());
                send(player, snap, npc, "", "hit");
            });
        } catch (RuntimeException ex) {
            inFlight.remove(snap.id());
            logThrottled("sched:" + npc.id(), "Could not schedule hit request: " + ex.getClass().getSimpleName());
        }
    }

    /** /npc say and normal chat both end up here. Main thread. */
    public void handleMessage(Player player, NpcDef npc, String text) {
        if (authDisabled.get()) return;
        if (!player.isOnline()) return;
        if (text.length() > plugin.npcConfig().maxMessageChars()) {
            player.sendMessage(Component.text("[NPC] That message is too long (max "
                    + plugin.npcConfig().maxMessageChars() + " characters)."));
            return;
        }
        if (!inFlight.add(player.getUniqueId())) return;
        if (!plugin.playerLimiter().allow(player.getUniqueId().toString())) {
            inFlight.remove(player.getUniqueId());
            return;
        }
        PlayerSnapshot snap = snapshot(player);
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> send(player, snap, npc, text, null));
        } catch (RuntimeException ex) {
            inFlight.remove(snap.id());
            logThrottled("sched:" + npc.id(), "Could not schedule chat request: " + ex.getClass().getSimpleName());
        }
    }

    private static PlayerSnapshot snapshot(Player player) {
        return new PlayerSnapshot(player.getUniqueId(), player.getName(), timeOfDay(player), biomeOf(player));
    }

    // --- request building (async) -------------------------------------------

    private void send(Player player, PlayerSnapshot snap, NpcDef npc, String message, String eventType) {
        try {
            UUID pid = snap.id();
            MemoryStore mem = plugin.memory();
            List<MemoryStore.Turn> recent = mem.recentTurns(pid, npc.id(), RECENT_TURNS);
            MemoryStore.MemoryRecord memory = mem.getMemory(pid, npc.id());
            List<String> worldEvents = mem.recentWorldEvents(5);

            JsonObject body = new JsonObject();
            body.addProperty("server_id", plugin.npcConfig().serverId());
            body.addProperty("npc_id", npc.id());
            body.addProperty("npc_name", npc.name());
            body.addProperty("persona", npc.persona());
            body.addProperty("player_name", snap.name());
            body.addProperty("player_id_hash", hashPlayer(pid));
            body.addProperty("message", message);
            JsonArray recentArr = new JsonArray();
            for (MemoryStore.Turn t : recent) {
                JsonObject o = new JsonObject();
                o.addProperty("role", t.role());
                o.addProperty("content", t.content());
                recentArr.add(o);
            }
            body.add("recent", recentArr);
            body.addProperty("summary", memory.summary());
            JsonArray facts = new JsonArray();
            for (String f : memory.facts()) facts.add(f);
            body.add("facts", facts);
            JsonArray events = new JsonArray();
            for (String e : worldEvents) events.add(e);
            body.add("world_events", events);
            JsonObject context = new JsonObject();
            context.addProperty("time", snap.timeOfDay());
            context.addProperty("biome", snap.biome());
            body.add("context", context);
            if (eventType != null) {
                JsonObject ev = new JsonObject();
                ev.addProperty("type", eventType);
                body.add("event", ev);
            }

            plugin.brain().chat(body).whenComplete((result, err) ->
                    onResult(player, snap, npc, message, eventType, result));
        } catch (RuntimeException ex) {
            inFlight.remove(snap.id());
            logThrottled("build:" + npc.id(), "Could not build request: " + ex.getClass().getSimpleName());
        }
    }

    private static String timeOfDay(Player player) {
        World w = player.getWorld();
        return w.isDayTime() ? "day" : "night";
    }

    private static String biomeOf(Player player) {
        try {
            Location loc = player.getLocation();
            return loc.getBlock().getBiome().getKey().getKey();
        } catch (RuntimeException ex) {
            return "unknown";
        }
    }

    static String hashPlayer(UUID id) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(id.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            return "unknown";
        }
    }

    // --- result handling (http thread) --------------------------------------

    private void onResult(Player player, PlayerSnapshot snap, NpcDef npc, String message,
                          String eventType, BrainClient.ChatResult result) {
        UUID pid = snap.id();
        try {
            if (!plugin.isEnabled()) return;
            if (result == null) {
                logThrottled("net:" + npc.id(), "No response from the backend");
                return;
            }
            int status = result.status();
            if (status == 200) updateLicenseFromRemaining(result.remaining());
            String cleaned = result.reply() == null
                    ? "" : ReplyParser.clean(result.reply(), plugin.npcConfig().maxReplyChars());
            if (status == 200 && !cleaned.isEmpty()) {
                MemoryStore mem = plugin.memory();
                if ("hit".equals(eventType)) {
                    mem.addTurn(pid, npc.id(), "event", "The player hit you.");
                } else {
                    mem.addTurn(pid, npc.id(), "player", message);
                }
                mem.addTurn(pid, npc.id(), "npc", cleaned);
                mem.touchPlayer(pid, npc.id(), snap.name());
                maybeSummarize(pid, npc, snap.name());
                Bukkit.getScheduler().runTask(plugin, () -> showReply(player, npc, cleaned, result.action()));
            } else if (status == 200) {
                logThrottled("empty:" + npc.id(), "Backend returned an empty reply");
            } else if (status == 402) {
                long now = System.currentTimeMillis();
                Long last = capNotice.get(pid);
                if (last == null || now - last > CAP_NOTICE_MILLIS) {
                    if (capNotice.size() >= MAX_TRACKED_KEYS) {
                        capNotice.entrySet().removeIf(e -> now - e.getValue() > CAP_NOTICE_MILLIS);
                        if (capNotice.size() >= MAX_TRACKED_KEYS) capNotice.clear();
                    }
                    capNotice.put(pid, now);
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (player.isOnline()) {
                            player.sendMessage(Component.text(plugin.npcConfig().capMessage()));
                        }
                    });
                }
            } else if (status == 401) {
                disableAuth("Backend rejected the credentials (401). NPC chat disabled until "
                        + "/npc reload. Check license-key / owner-key.");
            } else if (status == 429) {
                logThrottled("rate:" + npc.id(), "Backend rate limited (429)");
            } else if (status == 400) {
                logThrottled("bad:" + npc.id(), "Backend rejected the request (400)");
            } else {
                logThrottled("err:" + npc.id(), "Backend returned status " + status);
            }
        } finally {
            inFlight.remove(pid);
        }
    }

    private void showReply(Player player, NpcDef npc, String reply, BrainClient.Action action) {
        if (!player.isOnline() || !plugin.isEnabled()) return;
        Component line = Component.text("<" + npc.name() + "> " + reply);
        Location origin = player.getLocation();
        for (Player p : player.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(origin) <= 900.0) {
                p.sendMessage(line);
            }
        }
        if (action != null) {
            if ("look_at".equals(action.type())) {
                plugin.actions().lookAt(npc.id(), player);
            } else if ("walk_to".equals(action.type())) {
                plugin.actions().walkTo(npc.id(), player);
            }
        }
    }

    // --- summarisation --------------------------------------------------------

    private void maybeSummarize(UUID pid, NpcDef npc, String playerName) {
        MemoryStore mem = plugin.memory();
        int count = mem.countTurns(pid, npc.id());
        if (count <= KEEP_TURNS) return;
        // Summarise in bounded oldest-first batches so a long outage cannot overflow the
        // request budget or drop middle history when the model prompt is trimmed.
        List<MemoryStore.Turn> old = mem.oldestTurns(pid, npc.id(),
                Math.min(count - KEEP_TURNS, SUMMARY_BATCH));
        if (old.isEmpty()) return;
        summarize(pid, npc, playerName, old);
    }

    private void summarize(UUID pid, NpcDef npc, String playerName, List<MemoryStore.Turn> turns) {
        String key = pid + "|" + npc.id();
        if (!summarizing.add(key)) return;
        MemoryStore mem = plugin.memory();
        MemoryStore.MemoryRecord rec = mem.getMemory(pid, npc.id());
        String playerLabel = playerName == null || playerName.isBlank() ? "Player" : playerName;
        JsonObject body = new JsonObject();
        body.addProperty("server_id", plugin.npcConfig().serverId());
        body.addProperty("npc_id", npc.id());
        body.addProperty("npc_name", npc.name());
        body.addProperty("player_name", playerLabel);
        body.addProperty("existing_summary", rec.summary());
        JsonArray facts = new JsonArray();
        for (String f : rec.facts()) facts.add(f);
        body.add("facts", facts);
        JsonArray msgs = new JsonArray();
        for (MemoryStore.Turn t : turns) {
            JsonObject m = new JsonObject();
            m.addProperty("role", t.role());
            m.addProperty("content", t.content());
            msgs.add(m);
        }
        body.add("messages", msgs);

        plugin.brain().summarize(body).whenComplete((res, err) -> {
            summarizing.remove(key);
            if (!plugin.isEnabled()) return;
            if (err == null && res != null && res.status() == 200
                    && res.summary() != null && !res.summary().isBlank()) {
                idleRetryAfter.remove(key);
                mem.setMemory(pid, npc.id(), res.summary(), mergeFacts(rec.facts(), res.facts()));
                mem.deleteTurns(turns.stream().map(MemoryStore.Turn::id).toList());
            } else {
                if (res != null && res.status() == 401) {
                    disableAuth("Backend rejected the credentials on summarize (401). "
                            + "NPC chat disabled until /npc reload.");
                }
                logThrottled("sum:" + npc.id(), "Summarize failed (status "
                        + (res == null ? "none" : res.status()) + "), turns kept for next try");
            }
        });
    }

    /** Runs every minute on an async task: compress conversations idle for 30+ minutes. */
    public void runIdleSummaries() {
        if (authDisabled.get()) return;
        long now = System.currentTimeMillis();
        long cutoff = now - IDLE_MILLIS;
        for (MemoryStore.IdlePair pair : plugin.memory().idlePairs(cutoff)) {
            NpcDef npc = plugin.npcConfig().byId(pair.npcId());
            if (npc == null) continue;
            String key = pair.playerUuid() + "|" + npc.id();
            Long retryAfter = idleRetryAfter.get(key);
            if (retryAfter != null && now < retryAfter) continue;
            List<MemoryStore.Turn> turns = plugin.memory().oldestTurns(
                    pair.playerUuid(), npc.id(), SUMMARY_BATCH);
            if (turns.isEmpty()) continue;
            // If summarisation keeps failing, retry every 10 minutes instead of every minute.
            if (idleRetryAfter.size() >= MAX_TRACKED_KEYS) {
                idleRetryAfter.entrySet().removeIf(e -> now >= e.getValue());
                if (idleRetryAfter.size() >= MAX_TRACKED_KEYS) idleRetryAfter.clear();
            }
            idleRetryAfter.put(key, now + IDLE_RETRY_MILLIS);
            summarize(pair.playerUuid(), npc, pair.playerName(), turns);
        }
    }

    /** Keep existing facts if the model omitted the FACTS section on a summary pass. */
    static List<String> mergeFacts(List<String> existing, List<String> updated) {
        if (updated != null && !updated.isEmpty()) {
            return updated;
        }
        return existing == null ? List.of() : existing;
    }

    // --- logging --------------------------------------------------------------

    private void logThrottled(String key, String message) {
        long now = System.currentTimeMillis();
        Long last = errorLog.get(key);
        if (last != null && now - last < ERROR_LOG_MILLIS) return;
        errorLog.put(key, now);
        plugin.getLogger().warning(message);
    }
}
