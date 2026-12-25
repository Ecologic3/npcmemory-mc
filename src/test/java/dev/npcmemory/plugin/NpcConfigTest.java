package dev.npcmemory.plugin;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NpcConfigTest {

    private static final Logger LOG = Logger.getLogger("NpcConfigTest");

    private static World namedWorld(String name) {
        return (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[]{World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "toString" -> "World(" + name + ")";
                    case "hashCode" -> name.hashCode();
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    @Test
    void parsesTrimsClampsAndDeduplicates() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("license-key", "  npc_key  ");
        c.set("owner-key", "   ");
        c.set("backend-url", "https://brain.example.com///");
        c.set("cap-message", " ");
        c.set("max-message-chars", 9999);
        c.set("max-reply-chars", 1);
        c.set("npcs", java.util.List.of(
                java.util.Map.of("id", " bram ", "name", "", "persona", "Grumpy",
                        "world", "world", "x", 3.5, "y", -60.0, "z", 3.5, "radius", 999),
                java.util.Map.of("id", "bram", "name", "Duplicate"),
                java.util.Map.of("id", "hana", "name", "Hana", "x", 13.5, "y", -60.0, "z", 3.5,
                        "radius", 0),
                java.util.Map.of("id", "   ", "name", "Ignored")
        ));
        AtomicBoolean saved = new AtomicBoolean(false);
        NpcConfig cfg = NpcConfig.fromConfig(c, LOG, () -> saved.set(true));

        assertTrue(saved.get());
        assertNotNull(c.getString("server-id"));
        assertEquals("npc_key", cfg.licenseKey());
        assertEquals("", cfg.ownerKey());
        assertEquals("https://brain.example.com", cfg.backendUrl());
        assertEquals("The NPC seems too tired to talk right now.", cfg.capMessage());
        assertEquals(300, cfg.maxMessageChars());
        assertEquals(20, cfg.maxReplyChars());
        assertEquals(2, cfg.npcs().size());
        NpcDef bram = cfg.byId("bram");
        assertNotNull(bram);
        assertEquals("bram", bram.id());
        assertEquals("bram", bram.name());
        assertEquals("Grumpy", bram.persona());
        assertEquals(64.0, bram.radius(), 0.0);
        assertEquals(1.0, cfg.byId("hana").radius(), 0.0);
        assertNull(cfg.byId("missing"));
    }

    @Test
    void warnsOnPlainHttpRemoteBackendOnly() {
        java.util.List<String> warnings = new java.util.ArrayList<>();
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.addHandler(new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                if (record.getLevel() == java.util.logging.Level.WARNING) {
                    warnings.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        YamlConfiguration c = new YamlConfiguration();
        c.set("backend-url", "http://brain.example.com");
        NpcConfig.fromConfig(c, logger, () -> {
        });
        assertTrue(warnings.stream().anyMatch(w -> w.contains("plain http://")));
        warnings.clear();
        c.set("backend-url", "https://brain.example.com");
        NpcConfig.fromConfig(c, logger, () -> {
        });
        assertFalse(warnings.stream().anyMatch(w -> w.contains("plain http://")));
        c.set("backend-url", "http://127.0.0.1:8080");
        NpcConfig.fromConfig(c, logger, () -> {
        });
        assertFalse(warnings.stream().anyMatch(w -> w.contains("plain http://")));
    }

    @Test
    void nearestNpcRespectsWorldAndRadius() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("npcs", java.util.List.of(
                java.util.Map.of("id", "bram", "name", "Bram", "world", "world",
                        "x", 0.0, "y", 64.0, "z", 0.0, "radius", 2.0)
        ));
        NpcConfig cfg = NpcConfig.fromConfig(c, LOG, () -> {
        });
        World world = namedWorld("world");
        assertEquals("bram", cfg.nearestNpc(new Location(world, 1.0, 64.0, 0.0)).id());
        assertNull(cfg.nearestNpc(new Location(world, 3.0, 64.0, 0.0)));
        assertNull(cfg.nearestNpc(new Location(namedWorld("nether"), 0.0, 64.0, 0.0)));
    }

    @Test
    void clampsMaxReplyCharsToBackendTurnLimit() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("max-reply-chars", 1000);
        NpcConfig cfg = NpcConfig.fromConfig(c, LOG, () -> {
        });
        assertEquals(500, cfg.maxReplyChars());
    }
}
