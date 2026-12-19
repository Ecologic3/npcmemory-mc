package dev.npcmemory.plugin;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.ChunkLoadEvent;

/** Keeps NPCs alive, unkillable and quiet, and turns hits into conversation events. */
public final class NpcListener implements Listener {

    private final NpcPlugin plugin;

    public NpcListener(NpcPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        plugin.registry().ensureInChunk(event.getChunk());
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        String npcId = plugin.registry().npcIdOf(event.getEntity());
        if (npcId == null) return;
        event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent byEntity
                && byEntity.getDamager() instanceof Player player) {
            plugin.chatService().onHit(player, npcId);
        }
    }

    @EventHandler
    public void onInteract(PlayerInteractEntityEvent event) {
        if (plugin.registry().npcIdOf(event.getRightClicked()) != null) {
            event.setCancelled(true); // no villager trading screen in v0.1
        }
    }
}
