package dev.npcmemory.plugin;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs the two whitelisted physical actions on the main thread: look_at turns the NPC to face
 * the player, walk_to walks a few steps toward the player and then returns to its post.
 * Everything about the move is bounded: stop distance, the talk radius around the anchor, the
 * anchor chunk, timeouts, and a walk back. NPCs with AI off are switched on only while moving.
 */
public final class NpcActions {

    private static final double WALK_SPEED = 0.6;
    private static final double STOP_DISTANCE = 2.2;
    private static final double ARRIVED_HOME = 1.1;
    private static final double CHUNK_MARGIN = 0.6;
    private static final int WALK_TICKS = 120;      // 6 s
    private static final int PAUSE_TICKS = 70;      // 3.5 s before walking back
    private static final int RETURN_TICKS = 120;    // 6 s
    private static final int START_RETRY_TICKS = 20;
    private static final int START_SETTLE_TICKS = 8;  // let navigation pick up AI before pathing
    private static final int NO_PROGRESS_TICKS = 60;  // 3 s stuck/not moving toward target

    private final NpcPlugin plugin;
    private final Map<String, Move> moves = new ConcurrentHashMap<>();

    private enum Phase { TOWARD, PAUSE, RETURN }

    private static final class Move {
        final UUID player;
        Location target;
        BukkitTask task;
        Phase phase = Phase.TOWARD;
        boolean started;
        int ticks;
        double minDistSq = Double.MAX_VALUE;
        int noProgressTicks;

        Move(UUID player, Location target) {
            this.player = player;
            this.target = target;
        }
    }

    public NpcActions(NpcPlugin plugin) {
        this.plugin = plugin;
    }

    /** Main thread only. Turns the NPC to face the player without waking its AI. */
    public void lookAt(String npcId, Player player) {
        Entity e = plugin.registry().entity(npcId);
        if (e instanceof Mob mob) {
            face(mob, player);
        }
    }

    /** Main thread only. Starts walking toward the player and returns to the anchor afterwards. */
    public void walkTo(String npcId, Player player) {
        cancel(npcId);
        NpcDef def = plugin.npcConfig().byId(npcId);
        Entity e = plugin.registry().entity(npcId);
        if (def == null || !(e instanceof Mob mob)) return;
        if (!mob.getWorld().getName().equals(player.getWorld().getName())) return;
        Location target = boundedTarget(def, mob, player);
        if (target == null) return;
        if (mob.getLocation().distanceSquared(target) < STOP_DISTANCE * STOP_DISTANCE) {
            face(mob, player);
            return;
        }
        Move move = new Move(player.getUniqueId(), target);
        move.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(npcId, move), 2L, 2L);
        moves.put(npcId, move);
    }

    public void cancel(String npcId) {
        Move old = moves.remove(npcId);
        if (old != null) {
            old.task.cancel();
        }
        NpcDef def = plugin.npcConfig().byId(npcId);
        Entity e = def == null ? null : plugin.registry().entity(npcId);
        if (e instanceof Mob mob) {
            mob.getPathfinder().stopPathfinding();
            mob.setAI(false);
        }
    }

    public boolean isMoving(String npcId) {
        return moves.containsKey(npcId);
    }

    public void cancelAll() {
        for (String id : new ArrayList<>(moves.keySet())) {
            cancel(id);
        }
    }

    private void tick(String npcId, Move move) {
        if (moves.get(npcId) != move) {
            move.task.cancel();
            return;
        }
        NpcDef def = plugin.npcConfig().byId(npcId);
        Entity e = plugin.registry().entity(npcId);
        if (def == null || !(e instanceof Mob mob) || !mob.isValid()) {
            finish(npcId, move, null, false);
            return;
        }
        move.ticks += 2;
        switch (move.phase) {
            case TOWARD -> tickToward(npcId, def, mob, move);
            case PAUSE -> {
                Player p = Bukkit.getPlayer(move.player);
                if (p != null) face(mob, p);
                if (move.ticks >= PAUSE_TICKS) startReturn(npcId, def, mob, move);
            }
            case RETURN -> tickReturn(npcId, def, mob, move);
        }
    }

    private void tickToward(String npcId, NpcDef def, Mob mob, Move move) {
        Player p = Bukkit.getPlayer(move.player);
        Location anchor = anchor(def, mob.getWorld());
        if (p == null || !p.isOnline() || !p.getWorld().equals(mob.getWorld())) {
            startReturn(npcId, def, mob, move);
            return;
        }
        if (!move.target.getWorld().equals(mob.getWorld())) {
            finish(npcId, move, mob, true);
            return;
        }
        if (!move.started) {
            // Enable AI first and give navigation a few ticks to pick it up before asking
            // for a path; a path requested too soon after setAI(true) can fail.
            if (!mob.hasAI()) {
                mob.setAI(true);
            }
            if (move.ticks < START_SETTLE_TICKS) return;
            if (!mob.getPathfinder().moveTo(move.target, WALK_SPEED)) {
                if (move.ticks >= START_RETRY_TICKS) {
                    returnHome(mob, anchor);
                    finish(npcId, move, mob, true);
                }
                return;
            }
            move.started = true;
            move.minDistSq = mob.getLocation().distanceSquared(move.target);
            move.noProgressTicks = 0;
            return;
        }
        double dist = mob.getLocation().distance(p.getLocation());
        boolean reached = dist <= STOP_DISTANCE;
        double targetDistSq = mob.getLocation().distanceSquared(move.target);
        if (targetDistSq < move.minDistSq - 0.02) {
            move.minDistSq = targetDistSq;
            move.noProgressTicks = 0;
        } else {
            move.noProgressTicks += 2;
        }
        if (reached || move.ticks >= WALK_TICKS) {
            mob.getPathfinder().stopPathfinding();
            mob.setAI(false);
            face(mob, p);
            if (mob.getLocation().distanceSquared(anchor) <= ARRIVED_HOME * ARRIVED_HOME) {
                finish(npcId, move, mob, true);
            } else if (reached) {
                move.phase = Phase.PAUSE;
                move.ticks = 0;
            } else {
                startReturn(npcId, def, mob, move);
            }
        } else if (move.noProgressTicks >= NO_PROGRESS_TICKS) {
            // Pathfinder accepted the request but the villager is stuck or wandering.
            returnHome(mob, anchor);
            finish(npcId, move, mob, true);
        }
    }

    private void startReturn(String npcId, NpcDef def, Mob mob, Move move) {
        Location anchor = anchor(def, mob.getWorld());
        if (mob.getLocation().distanceSquared(anchor) <= ARRIVED_HOME * ARRIVED_HOME) {
            finish(npcId, move, mob, true);
            return;
        }
        move.phase = Phase.RETURN;
        move.started = false;
        move.ticks = 0;
        move.target = anchor;
        mob.setAI(true);
    }

    private void tickReturn(String npcId, NpcDef def, Mob mob, Move move) {
        Location anchor = anchor(def, mob.getWorld());
        boolean home = mob.getLocation().distanceSquared(anchor) <= ARRIVED_HOME * ARRIVED_HOME;
        if (home) {
            finish(npcId, move, mob, true);
            return;
        }
        if (!move.started) {
            if (move.ticks < 4) return;
            if (!mob.getPathfinder().moveTo(anchor, WALK_SPEED)) {
                if (move.ticks >= START_RETRY_TICKS) {
                    returnHome(mob, anchor);
                    finish(npcId, move, mob, true);
                }
                return;
            }
            move.started = true;
            move.ticks = 0;
            return;
        }
        if (move.ticks >= RETURN_TICKS) {
            returnHome(mob, anchor);
            finish(npcId, move, mob, true);
        }
    }

    private void returnHome(Mob mob, Location anchor) {
        mob.getPathfinder().stopPathfinding();
        mob.setAI(false);
        if (mob.getLocation().distanceSquared(anchor) > ARRIVED_HOME * ARRIVED_HOME) {
            // Path failed or timed out: never leave an NPC displaced from its configured post.
            mob.teleport(anchor);
        }
    }

    private void finish(String npcId, Move move, Mob mob, boolean stopAi) {
        if (moves.remove(npcId, move)) {
            move.task.cancel();
        }
        if (mob != null && stopAi) {
            mob.getPathfinder().stopPathfinding();
            mob.setAI(false);
        }
    }

    private static Location anchor(NpcDef def, World world) {
        return new Location(world, def.x(), def.y(), def.z());
    }

    /**
     * Target point clamped to the talk radius around the anchor and inside the anchor chunk,
     * so a wandering player cannot pull the NPC out of its configured area.
     */
    private static Location boundedTarget(NpcDef def, Mob mob, Player player) {
        World world = mob.getWorld();
        Location anchor = anchor(def, world);
        Location ploc = player.getLocation();
        double dx = ploc.getX() - anchor.getX();
        double dz = ploc.getZ() - anchor.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double maxRadius = Math.max(1.0, def.radius() - 0.5);
        double scale = dist > maxRadius ? maxRadius / dist : 1.0;
        double x = anchor.getX() + dx * scale;
        double z = anchor.getZ() + dz * scale;
        double minX = (chunkX(def) << 4) + CHUNK_MARGIN;
        double maxX = (chunkX(def) << 4) + 16 - CHUNK_MARGIN;
        double minZ = (chunkZ(def) << 4) + CHUNK_MARGIN;
        double maxZ = (chunkZ(def) << 4) + 16 - CHUNK_MARGIN;
        x = Math.max(minX, Math.min(maxX, x));
        z = Math.max(minZ, Math.min(maxZ, z));
        double y = anchor.getY();
        if (Math.abs(ploc.getY() - anchor.getY()) <= 1.0) {
            y = ploc.getY();
        }
        return new Location(world, x, y, z, anchor.getYaw(), 0f);
    }

    /** Direct head/body turn: works with AI off, unlike Mob.lookAt. */
    private static void face(Mob mob, Player player) {
        Location eye = mob.getEyeLocation();
        var dir = player.getEyeLocation().toVector().subtract(eye.toVector());
        if (dir.lengthSquared() < 1e-6) return;
        Location facing = eye.clone().setDirection(dir);
        float yaw = facing.getYaw();
        float pitch = Math.max(-40f, Math.min(40f, facing.getPitch()));
        mob.setRotation(yaw, pitch);
        mob.setBodyYaw(yaw);
    }

    private static int chunkX(NpcDef def) {
        return Math.floorDiv((int) Math.floor(def.x()), 16);
    }

    private static int chunkZ(NpcDef def) {
        return Math.floorDiv((int) Math.floor(def.z()), 16);
    }
}
