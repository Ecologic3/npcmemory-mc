package dev.npcmemory.plugin;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Captures normal chat and hands anything said near an NPC to ChatService (main thread). */
public final class ChatListener implements Listener {

    private final NpcPlugin plugin;

    public ChatListener(NpcPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        if (text.isEmpty()) return;
        Player player = event.getPlayer();
        // Snapshots (location, world, time, biome) must be read on the main thread.
        Bukkit.getScheduler().runTask(plugin, () -> plugin.chatService().onPlayerChat(player, text));
    }
}
