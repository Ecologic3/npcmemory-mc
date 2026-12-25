package dev.npcmemory.plugin;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Spawns and finds the NPC entities. Each NPC is a silent, AI-less villager tagged with its
 * npc_id in the persistent data container, so it survives chunk unloads and restarts.
 */
public final class NpcRegistry {

    private final NpcPlugin plugin;
    private final NamespacedKey key;
    private final Map<String, UUID> entities = new ConcurrentHashMap<>();

    public NpcRegistry(NpcPlugin plugin, NamespacedKey key) {
        this.plugin = plugin;
        this.key = key;
    }

    public String npcIdOf(Entity entity) {
        if (entity == null) return null;
        return entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    public void ensureAll() {
        for (NpcDef def : plugin.npcConfig().npcs()) {
            ensure(def);
        }
    }

    public void ensureInChunk(Chunk chunk) {
        // A config change only removes loaded entities on /npc reload. Clean up stale or
        // duplicate tagged entities when their chunk loads, so moved/removed NPCs never duplicate.
        java.util.Set<String> kept = new java.util.HashSet<>();
        for (Entity e : java.util.List.copyOf(java.util.Arrays.asList(chunk.getEntities()))) {
            String npcId = npcIdOf(e);
            if (npcId == null) continue;
            NpcDef def = plugin.npcConfig().byId(npcId);
            boolean belongsHere = def != null
                    && def.world().equals(chunk.getWorld().getName())
                    && chunkX(def) == chunk.getX()
                    && chunkZ(def) == chunk.getZ();
            if (!belongsHere || !kept.add(npcId)) {
                e.remove();
                if (!belongsHere) {
                    entities.remove(npcId);
                    plugin.getLogger().info("Removed stale NPC entity " + npcId + " from an old location");
                } else {
                    plugin.getLogger().info("Removed duplicate NPC entity " + npcId + " in anchor chunk");
                }
            }
        }
        for (NpcDef def : plugin.npcConfig().npcs()) {
            if (!def.world().equals(chunk.getWorld().getName())) continue;
            if (chunkX(def) == chunk.getX() && chunkZ(def) == chunk.getZ()) {
                ensure(def);
            }
        }
    }

    private static int chunkX(NpcDef def) {
        return Math.floorDiv((int) Math.floor(def.x()), 16);
    }

    private static int chunkZ(NpcDef def) {
        return Math.floorDiv((int) Math.floor(def.z()), 16);
    }

    /** Make sure the entity for this NPC exists if its chunk is loaded. Main thread only. */
    public void ensure(NpcDef def) {
        World world = Bukkit.getWorld(def.world());
        if (world == null) return;
        Entity known = tracked(def);
        if (known != null) {
            if (!def.world().equals(known.getWorld().getName())) {
                known.remove();
                entities.remove(def.id());
            } else {
                configure(def, known, true);
                return;
            }
        }
        int cx = chunkX(def);
        int cz = chunkZ(def);
        if (!world.isChunkLoaded(cx, cz)) return;
        Chunk chunk = world.getChunkAt(cx, cz);
        for (Entity e : chunk.getEntities()) {
            if (def.id().equals(npcIdOf(e))) {
                entities.put(def.id(), e.getUniqueId());
                configure(def, e, true);
                return;
            }
        }
        Location loc = new Location(world, def.x(), def.y(), def.z(), 0f, 0f);
        Villager v = world.spawn(loc, Villager.class, CreatureSpawnEvent.SpawnReason.CUSTOM, false, e -> {
        });
        v.getPersistentDataContainer().set(key, PersistentDataType.STRING, def.id());
        configure(def, v, false);
        entities.put(def.id(), v.getUniqueId());
        plugin.getLogger().info("Spawned NPC " + def.id() + " at " + def.x() + ", " + def.y() + ", " + def.z());
    }

    /** Re-apply name, anchor and villager flags on an existing entity (also repairs drift after a crash). */
    private void configure(NpcDef def, Entity e, boolean snapToAnchor) {
        if (!def.name().equals(nameOf(e))) {
            e.customName(Component.text(def.name()));
            e.setCustomNameVisible(true);
        }
        if (snapToAnchor) {
            Location cur = e.getLocation();
            Location anchor = new Location(e.getWorld(), def.x(), def.y(), def.z(), cur.getYaw(), cur.getPitch());
            if (cur.distanceSquared(anchor) > 0.0025) {
                e.teleport(anchor);
            }
        }
        if (e instanceof Villager v) {
            v.setCustomNameVisible(true);
            Bukkit.getMobGoals().removeAllGoals(v);
            boolean moving = plugin.actions() != null && plugin.actions().isMoving(def.id());
            if (!moving) {
                v.getPathfinder().stopPathfinding();
                v.setAI(false);
            }
            v.setCanPickupItems(false);
            v.setSilent(true);
            v.setPersistent(true);
            v.setRemoveWhenFarAway(false);
            v.setCollidable(false);
            v.setInvulnerable(false); // damage is cancelled in NpcListener, which also fires the hit hook
        }
    }

    /** Entity for an NPC id, or null when its chunk is not loaded. Main thread only. */
    public Entity entity(String npcId) {
        NpcDef def = plugin.npcConfig().byId(npcId);
        if (def == null) return null;
        Entity known = tracked(def);
        if (known != null) return known;
        World world = Bukkit.getWorld(def.world());
        if (world == null) return null;
        int cx = chunkX(def);
        int cz = chunkZ(def);
        if (!world.isChunkLoaded(cx, cz)) return null;
        for (Entity e : world.getChunkAt(cx, cz).getEntities()) {
            if (npcId.equals(npcIdOf(e))) {
                entities.put(npcId, e.getUniqueId());
                return e;
            }
        }
        return null;
    }

    /** Removes all loaded tagged NPC entities; used by /npc reload so changed coords do not duplicate. */
    public void removeAll() {
        for (World world : Bukkit.getWorlds()) {
            for (Entity e : world.getEntities()) {
                if (npcIdOf(e) != null) {
                    e.remove();
                }
            }
        }
        entities.clear();
    }

    private Entity tracked(NpcDef def) {
        UUID uuid = entities.get(def.id());
        if (uuid == null) return null;
        Entity e = Bukkit.getEntity(uuid);
        if (e == null || !e.isValid()) return null;
        if (!def.id().equals(npcIdOf(e))) return null;
        return e;
    }

    private static String nameOf(Entity entity) {
        Component name = entity.customName();
        return name == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                .plainText().serialize(name);
    }
}
