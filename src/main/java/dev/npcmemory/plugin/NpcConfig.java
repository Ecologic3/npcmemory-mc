package dev.npcmemory.plugin;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Immutable snapshot of config.yml. Reloaded by /npc reload. */
public final class NpcConfig {

    private final String licenseKey;
    private final String ownerKey;
    private final String serverId;
    private final String backendUrl;
    private final String capMessage;
    private final int maxMessageChars;
    private final int maxReplyChars;
    private final List<NpcDef> npcs;

    private NpcConfig(String licenseKey, String ownerKey, String serverId, String backendUrl,
                      String capMessage, int maxMessageChars, int maxReplyChars, List<NpcDef> npcs) {
        this.licenseKey = licenseKey;
        this.ownerKey = ownerKey;
        this.serverId = serverId;
        this.backendUrl = backendUrl;
        this.capMessage = capMessage;
        this.maxMessageChars = maxMessageChars;
        this.maxReplyChars = maxReplyChars;
        this.npcs = npcs;
    }

    public static NpcConfig load(NpcPlugin plugin) {
        return fromConfig(plugin.getConfig(), plugin.getLogger(), plugin::saveConfig);
    }

    static NpcConfig fromConfig(FileConfiguration c, java.util.logging.Logger logger, Runnable save) {
        String serverId = c.getString("server-id", "");
        if (serverId == null || serverId.isBlank()) {
            serverId = UUID.randomUUID().toString();
            c.set("server-id", serverId);
            save.run();
        }
        List<NpcDef> npcs = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<?, ?> m : c.getMapList("npcs")) {
            String id = str(m.get("id"), "").trim();
            if (id.isBlank()) continue;
            if (id.length() > 64) {
                logger.warning("NPC id longer than 64 chars ignored: " + id.substring(0, 24) + "...");
                continue;
            }
            if (!seen.add(id)) {
                logger.warning("Duplicate NPC id '" + id + "' in config.yml; ignoring the later entry.");
                continue;
            }
            String name = str(m.get("name"), id).trim();
            if (name.isBlank()) name = id;
            if (name.length() > 64) {
                logger.warning("NPC name for '" + id + "' longer than 64 chars, truncated.");
                name = name.substring(0, 64);
            }
            String persona = str(m.get("persona"), "");
            if (persona.length() > 1000) {
                logger.warning("Persona for NPC '" + id + "' longer than 1000 chars, truncated.");
                persona = persona.substring(0, 1000);
            }
            String world = str(m.get("world"), "world").trim();
            if (world.isBlank()) world = "world";
            npcs.add(new NpcDef(
                    id,
                    name,
                    persona,
                    world,
                    num(m.get("x"), 0.0),
                    num(m.get("y"), 64.0),
                    num(m.get("z"), 0.0),
                    Math.min(64.0, Math.max(1.0, num(m.get("radius"), 8.0)))
            ));
        }
        String backendRaw = orEmpty(c.getString("backend-url"));
        String backendUrl = trimSlash(backendRaw.isBlank() ? "http://127.0.0.1:8080" : backendRaw);
        if (!backendUrl.startsWith("http://") && !backendUrl.startsWith("https://")) {
            logger.warning("backend-url must start with http:// or https:// (got '"
                    + backendUrl + "'); chat will fail until fixed.");
        } else if (backendUrl.startsWith("http://") && !isLocalBackend(backendUrl)) {
            logger.warning("backend-url uses plain http:// to a remote host; the license key "
                    + "would travel unencrypted. Use https:// in production.");
        }
        String capMessage = c.getString("cap-message", "The NPC seems too tired to talk right now.");
        if (capMessage == null || capMessage.isBlank()) {
            capMessage = "The NPC seems too tired to talk right now.";
        }
        return new NpcConfig(
                orEmpty(c.getString("license-key")),
                orEmpty(c.getString("owner-key")),
                serverId,
                backendUrl,
                capMessage,
                Math.min(300, Math.max(50, c.getInt("max-message-chars", 300))),
                Math.min(1000, Math.max(20, c.getInt("max-reply-chars", 200))),
                List.copyOf(npcs)
        );
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s.trim();
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }

    private static double num(Object o, double def) {
        if (o instanceof Number n) return n.doubleValue();
        if (o != null) {
            try {
                return Double.parseDouble(String.valueOf(o));
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return def;
    }

    private static String trimSlash(String s) {
        String out = s;
        while (out.endsWith("/")) out = out.substring(0, out.length() - 1);
        return out;
    }

    private static boolean isLocalBackend(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            if (host == null) return false;
            String h = host.toLowerCase(java.util.Locale.ROOT);
            return h.equals("localhost") || h.equals("127.0.0.1") || h.equals("::1")
                    || h.equals("[::1]");
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public String licenseKey() {
        return licenseKey;
    }

    public String ownerKey() {
        return ownerKey;
    }

    public String serverId() {
        return serverId;
    }

    public String backendUrl() {
        return backendUrl;
    }

    public String capMessage() {
        return capMessage;
    }

    public int maxMessageChars() {
        return maxMessageChars;
    }

    public int maxReplyChars() {
        return maxReplyChars;
    }

    public List<NpcDef> npcs() {
        return npcs;
    }

    public NpcDef byId(String id) {
        for (NpcDef d : npcs) {
            if (d.id().equals(id)) return d;
        }
        return null;
    }

    /** Nearest NPC within its own talk radius of the given location, or null. */
    public NpcDef nearestNpc(Location loc) {
        World world = loc.getWorld();
        if (world == null) return null;
        NpcDef best = null;
        double bestDist = Double.MAX_VALUE;
        for (NpcDef d : npcs) {
            if (!d.world().equals(world.getName())) continue;
            double dx = d.x() - loc.getX();
            double dy = d.y() - loc.getY();
            double dz = d.z() - loc.getZ();
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (dist <= d.radius() && dist < bestDist) {
                best = d;
                bestDist = dist;
            }
        }
        return best;
    }
}
