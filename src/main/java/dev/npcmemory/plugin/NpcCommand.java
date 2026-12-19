package dev.npcmemory.plugin;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Locale;

/** /npc reload | list | status | say <npcId> <message> */
public final class NpcCommand implements CommandExecutor {

    private final NpcPlugin plugin;

    public NpcCommand(NpcPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("npcmemory.admin")) {
            sender.sendMessage("You do not have permission.");
            return true;
        }
        if (args.length == 0) {
            usage(sender);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> {
                plugin.reloadAll();
                sender.sendMessage("NpcMemory reloaded: " + plugin.npcConfig().npcs().size() + " NPC(s).");
            }
            case "list" -> {
                for (NpcDef d : plugin.npcConfig().npcs()) {
                    sender.sendMessage(d.id() + " (" + d.name() + ") at " + d.world() + " "
                            + d.x() + ", " + d.y() + ", " + d.z() + " r=" + d.radius());
                }
            }
            case "status" -> {
                NpcConfig c = plugin.npcConfig();
                sender.sendMessage("backend: " + c.backendUrl());
                sender.sendMessage("server-id: " + c.serverId());
                sender.sendMessage("credentials: " + credentialsState());
                sender.sendMessage("npcs: " + c.npcs().size()
                        + ", chat disabled: " + plugin.chatService().authDisabled());
                if (!c.licenseKey().isBlank()) {
                    plugin.chatService().refreshLicenseIfDue();
                    BrainClient.LicenseResult lic = plugin.chatService().cachedLicense();
                    if (lic == null) {
                        sender.sendMessage("license: not checked yet (no response from backend)");
                    } else if (lic.status() == 200) {
                        String limit = lic.linesLimit() < 0 ? "unlimited" : String.valueOf(lic.linesLimit());
                        long ageSec = Math.max(0L,
                                (System.currentTimeMillis() - plugin.chatService().licenseFetchedAt()) / 1000L);
                        sender.sendMessage("license: tier=" + lic.tier() + ", used=" + lic.linesUsed()
                                + ", limit=" + limit + ", resets=" + lic.resetAt()
                                + " (checked " + ageSec + "s ago)");
                    } else {
                        sender.sendMessage("license: check failed (status " + lic.status() + ")");
                    }
                } else if (!c.ownerKey().isBlank()) {
                    sender.sendMessage("license: not used (owner key / BYO mode)");
                }
            }
            case "say" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Only a player can say something to an NPC.");
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage("Usage: /npc say <npcId> <message>");
                    return true;
                }
                NpcDef npc = plugin.npcConfig().byId(args[1]);
                if (npc == null) {
                    sender.sendMessage("Unknown NPC: " + args[1]);
                    return true;
                }
                String message = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                plugin.chatService().handleMessage(player, npc, message);
            }
            default -> usage(sender);
        }
        return true;
    }

    private String credentialsState() {
        NpcConfig c = plugin.npcConfig();
        if (!c.licenseKey().isBlank() && !c.ownerKey().isBlank()) {
            return "both license-key and owner-key set (license-key wins, fix your config)";
        }
        if (!c.licenseKey().isBlank()) return "license key (pro_hosted)";
        if (!c.ownerKey().isBlank()) return "owner key (lite / pro_byo)";
        return "none set: every request will be rejected with 401";
    }

    private void usage(CommandSender sender) {
        sender.sendMessage("/npc reload | list | status | say <npcId> <message>");
    }
}
