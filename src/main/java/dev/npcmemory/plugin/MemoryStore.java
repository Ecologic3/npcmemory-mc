package dev.npcmemory.plugin;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.lang.reflect.Type;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Per-server memory: turns, rolling summary + facts per (player, npc), and shared world events.
 * Everything stays on the customer's server in plugins/NpcMemory/memory.db.
 */
public final class MemoryStore implements AutoCloseable {

    public record Turn(long id, String role, String content) {
    }

    public record MemoryRecord(String summary, List<String> facts) {
    }

    public record IdlePair(UUID playerUuid, String npcId, String playerName) {
    }

    private static final Type FACT_LIST = new TypeToken<List<String>>() {
    }.getType();

    private final Connection conn;
    private final Object lock = new Object();
    private final Gson gson = new Gson();
    private final Logger log;

    public MemoryStore(File file, Logger log) {
        this.log = log;
        try {
            File parent = file.getParentFile();
            if (parent != null) parent.mkdirs();
            conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("CREATE TABLE IF NOT EXISTS memory ("
                        + "player_uuid TEXT NOT NULL, npc_id TEXT NOT NULL, "
                        + "player_name TEXT NOT NULL DEFAULT '', "
                        + "summary TEXT NOT NULL DEFAULT '', facts TEXT NOT NULL DEFAULT '[]', "
                        + "updated_at INTEGER NOT NULL, PRIMARY KEY (player_uuid, npc_id))");
                st.execute("CREATE TABLE IF NOT EXISTS turns ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT, player_uuid TEXT NOT NULL, "
                        + "npc_id TEXT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, "
                        + "ts INTEGER NOT NULL)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_turns_pair ON turns(player_uuid, npc_id, id)");
                st.execute("CREATE TABLE IF NOT EXISTS world_events ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT, npc_id TEXT NOT NULL, "
                        + "description TEXT NOT NULL, ts INTEGER NOT NULL)");
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not open memory.db: " + e.getMessage(), e);
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            try {
                conn.close();
            } catch (SQLException ignored) {
                // shutting down anyway
            }
        }
    }

    // --- turns -------------------------------------------------------------

    public void addTurn(UUID player, String npcId, String role, String content) {
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO turns(player_uuid, npc_id, role, content, ts) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                ps.setString(3, role);
                ps.setString(4, content);
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                log.warning("addTurn failed: " + e.getMessage());
            }
        }
    }

    /** Last {@code limit} turns, oldest first. */
    public List<Turn> recentTurns(UUID player, String npcId, int limit) {
        List<Turn> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT id, role, content FROM turns WHERE player_uuid = ? AND npc_id = ? "
                            + "ORDER BY id DESC LIMIT ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                ps.setInt(3, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Turn(rs.getLong(1), rs.getString(2), rs.getString(3)));
                    }
                }
            } catch (SQLException e) {
                log.warning("recentTurns failed: " + e.getMessage());
            }
        }
        Collections.reverse(out);
        return out;
    }

    public int countTurns(UUID player, String npcId) {
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT COUNT(*) FROM turns WHERE player_uuid = ? AND npc_id = ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getInt(1) : 0;
                }
            } catch (SQLException e) {
                log.warning("countTurns failed: " + e.getMessage());
                return 0;
            }
        }
    }

    /** Oldest {@code count} turns, oldest first. */
    public List<Turn> oldestTurns(UUID player, String npcId, int count) {
        List<Turn> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT id, role, content FROM turns WHERE player_uuid = ? AND npc_id = ? "
                            + "ORDER BY id ASC LIMIT ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                ps.setInt(3, count);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Turn(rs.getLong(1), rs.getString(2), rs.getString(3)));
                    }
                }
            } catch (SQLException e) {
                log.warning("oldestTurns failed: " + e.getMessage());
            }
        }
        return out;
    }

    public List<Turn> allTurns(UUID player, String npcId) {
        List<Turn> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT id, role, content FROM turns WHERE player_uuid = ? AND npc_id = ? ORDER BY id ASC")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(new Turn(rs.getLong(1), rs.getString(2), rs.getString(3)));
                    }
                }
            } catch (SQLException e) {
                log.warning("allTurns failed: " + e.getMessage());
            }
        }
        return out;
    }

    public void deleteTurns(List<Long> ids) {
        if (ids.isEmpty()) return;
        synchronized (lock) {
            try {
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM turns WHERE id = ?")) {
                    for (Long id : ids) {
                        ps.setLong(1, id);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                conn.commit();
            } catch (SQLException e) {
                try {
                    conn.rollback();
                } catch (SQLException ignored) {
                    // nothing to do
                }
                log.warning("deleteTurns failed: " + e.getMessage());
            } finally {
                try {
                    conn.setAutoCommit(true);
                } catch (SQLException ignored) {
                    // nothing to do
                }
            }
        }
    }

    // --- memory ------------------------------------------------------------

    public MemoryRecord getMemory(UUID player, String npcId) {
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT summary, facts FROM memory WHERE player_uuid = ? AND npc_id = ?")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        String summary = rs.getString(1);
                        List<String> facts = parseFacts(rs.getString(2));
                        return new MemoryRecord(summary == null ? "" : summary, facts);
                    }
                }
            } catch (SQLException e) {
                log.warning("getMemory failed: " + e.getMessage());
            }
        }
        return new MemoryRecord("", List.of());
    }

    public void setMemory(UUID player, String npcId, String summary, List<String> facts) {
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO memory(player_uuid, npc_id, summary, facts, updated_at) VALUES (?, ?, ?, ?, ?) "
                            + "ON CONFLICT(player_uuid, npc_id) DO UPDATE SET summary = excluded.summary, "
                            + "facts = excluded.facts, updated_at = excluded.updated_at")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                ps.setString(3, summary == null ? "" : summary);
                ps.setString(4, gson.toJson(facts == null ? List.of() : facts));
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                log.warning("setMemory failed: " + e.getMessage());
            }
        }
    }

    /** Remember the player's current display name for idle summarisation. */
    public void touchPlayer(UUID player, String npcId, String playerName) {
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO memory(player_uuid, npc_id, player_name, updated_at) VALUES (?, ?, ?, ?) "
                            + "ON CONFLICT(player_uuid, npc_id) DO UPDATE SET player_name = excluded.player_name, "
                            + "updated_at = excluded.updated_at")) {
                ps.setString(1, player.toString());
                ps.setString(2, npcId);
                ps.setString(3, playerName == null ? "" : playerName);
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                log.warning("touchPlayer failed: " + e.getMessage());
            }
        }
    }

    private List<String> parseFacts(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            List<String> facts = gson.fromJson(json, FACT_LIST);
            return facts == null ? List.of() : facts;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    // --- world events (shared gossip between NPCs) ---------------------------

    public void addWorldEvent(String npcId, String description) {
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO world_events(npc_id, description, ts) VALUES (?, ?, ?)")) {
                ps.setString(1, npcId);
                ps.setString(2, description);
                ps.setLong(3, System.currentTimeMillis());
                ps.executeUpdate();
            } catch (SQLException e) {
                log.warning("addWorldEvent failed: " + e.getMessage());
            }
            try (Statement st = conn.createStatement()) {
                st.executeUpdate("DELETE FROM world_events WHERE id NOT IN "
                        + "(SELECT id FROM world_events ORDER BY id DESC LIMIT 50)");
            } catch (SQLException e) {
                log.warning("prune world_events failed: " + e.getMessage());
            }
        }
    }

    /** Newest {@code limit} events, oldest first, with a short age suffix. */
    public List<String> recentWorldEvents(int limit) {
        List<String> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT description, ts FROM world_events ORDER BY id DESC LIMIT ?")) {
                ps.setInt(1, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(rs.getString(1) + " (" + age(System.currentTimeMillis() - rs.getLong(2)) + ")");
                    }
                }
            } catch (SQLException e) {
                log.warning("recentWorldEvents failed: " + e.getMessage());
            }
        }
        Collections.reverse(out);
        return out;
    }

    private static String age(long millis) {
        long minutes = Math.max(0, millis / 60_000L);
        if (minutes < 1) return "just now";
        if (minutes < 60) return minutes + "m ago";
        long hours = minutes / 60;
        if (hours < 48) return hours + "h ago";
        return (hours / 24) + "d ago";
    }

    // --- idle summarisation --------------------------------------------------

    /** Pairs whose newest turn is older than {@code cutoffMillis} (epoch millis). */
    public List<IdlePair> idlePairs(long cutoffMillis) {
        List<IdlePair> out = new ArrayList<>();
        synchronized (lock) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT t.player_uuid, t.npc_id, COALESCE(m.player_name, '') "
                            + "FROM turns t LEFT JOIN memory m ON m.player_uuid = t.player_uuid AND m.npc_id = t.npc_id "
                            + "GROUP BY t.player_uuid, t.npc_id HAVING MAX(t.ts) < ?")) {
                ps.setLong(1, cutoffMillis);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        try {
                            out.add(new IdlePair(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3)));
                        } catch (IllegalArgumentException ignored) {
                            // bad row, skip
                        }
                    }
                }
            } catch (SQLException e) {
                log.warning("idlePairs failed: " + e.getMessage());
            }
        }
        return out;
    }
}
