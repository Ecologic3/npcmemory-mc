package dev.npcmemory.plugin;

/** One configured NPC. Coordinates are the anchor point; radius is the talk range. */
public record NpcDef(String id, String name, String persona, String world,
                     double x, double y, double z, double radius) {
}
