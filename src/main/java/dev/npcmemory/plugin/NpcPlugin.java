package dev.npcmemory.plugin;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/** NpcMemory: AI NPCs that remember players. Server-side Paper plugin, no client mod. */
public final class NpcPlugin extends JavaPlugin {

    private NamespacedKey npcKey;
    private volatile NpcConfig npcConfig;
    private MemoryStore memory;
    private BrainClient brain;
    private NpcRegistry registry;
    private NpcActions actions;
    private ChatService chatService;
    private RateLimiter playerLimiter;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.npcKey = new NamespacedKey(this, "npc_id");
        this.npcConfig = NpcConfig.load(this);
        this.memory = new MemoryStore(new File(getDataFolder(), "memory.db"), getLogger());
        this.brain = new BrainClient(this);
        this.registry = new NpcRegistry(this, npcKey);
        this.actions = new NpcActions(this);
        this.playerLimiter = new RateLimiter(5, 60_000L);
        this.chatService = new ChatService(this);

        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new NpcListener(this), this);

        PluginCommand command = getCommand("npc");
        if (command != null) {
            command.setExecutor(new NpcCommand(this));
        }

        Bukkit.getScheduler().runTask(this, () -> registry.ensureAll());
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> chatService.refreshLicenseIfDue());
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, () -> {
            chatService.runIdleSummaries();
            chatService.refreshLicenseIfDue();
        }, 1200L, 1200L);

        getLogger().info("NpcMemory enabled: " + npcConfig.npcs().size() + " NPC(s), backend "
                + npcConfig.backendUrl());
        if (npcConfig.licenseKey().isBlank() && npcConfig.ownerKey().isBlank()) {
            getLogger().warning("No license-key and no owner-key in config.yml: NPC chat will not work.");
        }
        if (!npcConfig.licenseKey().isBlank() && !npcConfig.ownerKey().isBlank()) {
            getLogger().warning("Both license-key and owner-key are set: using license-key, ignoring owner-key.");
        }
    }

    @Override
    public void onDisable() {
        if (actions != null) {
            actions.cancelAll();
        }
        if (brain != null) {
            brain.close();
        }
        if (memory != null) {
            memory.close();
        }
    }

    /** /npc reload: re-read config.yml, reset auth state, respawn NPCs cleanly. */
    public void reloadAll() {
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(this, this::reloadAll);
            return;
        }
        reloadConfig();
        if (actions != null) actions.cancelAll();
        this.npcConfig = NpcConfig.load(this);
        this.chatService.resetAuth();
        this.registry.removeAll();
        this.registry.ensureAll();
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> chatService.refreshLicenseIfDue());
    }

    public NamespacedKey npcKey() {
        return npcKey;
    }

    public NpcConfig npcConfig() {
        return npcConfig;
    }

    public MemoryStore memory() {
        return memory;
    }

    public BrainClient brain() {
        return brain;
    }

    public NpcRegistry registry() {
        return registry;
    }

    public NpcActions actions() {
        return actions;
    }

    public ChatService chatService() {
        return chatService;
    }

    public RateLimiter playerLimiter() {
        return playerLimiter;
    }
}
