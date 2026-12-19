package dev.npcmemory.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryStoreTest {

    private static final Logger LOG = Logger.getLogger("MemoryStoreTest");

    @Test
    void turnsRoundTripOrderAndDelete(@TempDir Path dir) {
        UUID p = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        try (MemoryStore mem = new MemoryStore(dir.resolve("memory.db").toFile(), LOG)) {
            mem.addTurn(p, "bram", "player", "hello");
            mem.addTurn(p, "bram", "npc", "what do you want");
            mem.addTurn(p, "bram", "event", "The player hit you.");
            mem.addTurn(other, "bram", "player", "other player");

            assertEquals(3, mem.countTurns(p, "bram"));
            assertEquals(1, mem.countTurns(other, "bram"));
            List<MemoryStore.Turn> recent = mem.recentTurns(p, "bram", 2);
            assertEquals(2, recent.size());
            assertEquals("npc", recent.get(0).role());
            assertEquals("event", recent.get(1).role());
            List<MemoryStore.Turn> oldest = mem.oldestTurns(p, "bram", 2);
            assertEquals("player", oldest.get(0).role());
            assertEquals("npc", oldest.get(1).role());
            mem.deleteTurns(oldest.stream().map(MemoryStore.Turn::id).toList());
            assertEquals(1, mem.countTurns(p, "bram"));
            mem.deleteTurns(List.of());
            assertEquals(1, mem.countTurns(p, "bram"));
        }
    }

    @Test
    void memorySurvivesReopenAndIdlePairsWork(@TempDir Path dir) {
        UUID p = UUID.randomUUID();
        Path db = dir.resolve("memory.db");
        try (MemoryStore mem = new MemoryStore(db.toFile(), LOG)) {
            mem.setMemory(p, "bram", "We talked about ale.", List.of("Adam owes me for ale"));
            mem.touchPlayer(p, "bram", "Adam_2");
            mem.addTurn(p, "bram", "player", "hi");
        }
        try (MemoryStore mem = new MemoryStore(db.toFile(), LOG)) {
            MemoryStore.MemoryRecord rec = mem.getMemory(p, "bram");
            assertEquals("We talked about ale.", rec.summary());
            assertEquals(List.of("Adam owes me for ale"), rec.facts());
            assertEquals("hi", mem.recentTurns(p, "bram", 5).get(0).content());
            List<MemoryStore.IdlePair> idle = mem.idlePairs(System.currentTimeMillis() + 1_000L);
            assertEquals(1, idle.size());
            assertEquals(p, idle.get(0).playerUuid());
            assertEquals("bram", idle.get(0).npcId());
            assertEquals("Adam_2", idle.get(0).playerName());
            assertTrue(mem.idlePairs(System.currentTimeMillis() - 60_000L).isEmpty());
        }
    }

    @Test
    void worldEventsAreOrderedAndPruned(@TempDir Path dir) {
        try (MemoryStore mem = new MemoryStore(dir.resolve("memory.db").toFile(), LOG)) {
            for (int i = 0; i < 55; i++) {
                mem.addWorldEvent("bram", "event-" + i);
            }
            List<String> recent = mem.recentWorldEvents(5);
            assertEquals(5, recent.size());
            assertTrue(recent.get(0).startsWith("event-50 ("));
            assertTrue(recent.get(4).startsWith("event-54 ("));
        }
    }

    @Test
    void corruptMemoryFactsFallBackToEmpty(@TempDir Path dir) {
        UUID p = UUID.randomUUID();
        try (MemoryStore mem = new MemoryStore(dir.resolve("memory.db").toFile(), LOG)) {
            mem.setMemory(p, "bram", "ok", null);
            assertEquals(List.of(), mem.getMemory(p, "bram").facts());
        }
    }
}
