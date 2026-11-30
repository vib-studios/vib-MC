package net.vibmc.server;

import net.vibmc.command.CommandManager;
import net.vibmc.entity.ServerPlayer;
import net.vibmc.network.NetworkServer;
import net.vibmc.player.PlayerManager;
import net.vibmc.permission.OperatorManager;
import net.vibmc.plugin.PluginManager;
import net.vibmc.server.util.Logger;
import net.vibmc.world.WorldManager;

import java.io.IOException;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

public final class VibMC {
    private static VibMC instance;

    private final ServerConfig config;
    private final Logger logger;
    private final WorldManager worldManager;
    private final PluginManager pluginManager;
    private final PlayerManager playerManager;
    private final net.vibmc.entity.mob.MobManager mobManager;
    private final NetworkServer networkServer;
    private final CommandManager commandManager;
    private final OperatorManager operatorManager;

    private volatile boolean running;
    private volatile boolean pluginsEnabled;
    private static final int MAX_QUEUED_MAIN_THREAD_TASKS = 65536;
    private static final int MAX_MAIN_THREAD_TASKS_PER_TICK = 10000;

    private volatile boolean automaticSaving = true;
    private final Queue<Runnable> mainThreadTasks = new ConcurrentLinkedQueue<>();
    private final Queue<Runnable> criticalMainThreadTasks = new ConcurrentLinkedQueue<>();
    private final AtomicInteger queuedMainThreadTaskCount = new AtomicInteger();
    private volatile Thread tickThread;
    private long tickCounter;

    private VibMC(ServerConfig config) throws IOException {
        instance = this;
        this.config = config;
        this.logger = new Logger("vib-MC", config.debug());
        if (!config.onlineMode()) {
            logger.warn("Server is running in OFFLINE mode (online-mode=false). "
                    + "Player identities are NOT authenticated and can be spoofed. "
                    + "For public servers, set online-mode=true.");
        }
        if (config.generateStructures()) {
            try {
                net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry.reload();
                net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry.reload();
            } catch (IOException e) {
                logger.warn("Could not load vanilla structure/feature data: %s", e);
                net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry.clear();
                net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry.clear();
            }
        } else {
            net.vibmc.world.gen.vanilla.structure.VanillaStructureRegistry.clear();
            net.vibmc.world.gen.vanilla.feature.VanillaFeatureRegistry.clear();
        }
        this.worldManager = new WorldManager(config);
        this.pluginManager = new PluginManager();
        this.playerManager = new PlayerManager();
        this.mobManager = new net.vibmc.entity.mob.MobManager();
        this.worldManager.restoreEntities(this.mobManager);
        this.networkServer = new NetworkServer();
        this.operatorManager = new OperatorManager(java.nio.file.Paths.get("ops.json"));
        this.commandManager = new CommandManager();
    }

    public static void main(String[] args) {
        // New JDKs warn that Netty's sun.misc.Unsafe allocation path is terminally deprecated.
        // Prefer the supported allocator path; this must be set before PacketEvents loads Netty.
        if (System.getProperty("io.netty.noUnsafe") == null) {
            System.setProperty("io.netty.noUnsafe", "true");
        }
        try {
            ServerConfig config = ServerConfig.load("server.properties");
            if (config.useLegacyProxyForwarding() && !config.onlineMode()) {
                throw new IOException("proxy-mode=legacy requires online-mode=true");
            }
            // Registry data now comes from PacketEvents versioned registries + ViaVersion mappings NBT
            // read via PacketEvents NBT reader (ViaMappings). No minecraft-data initialization needed.
            net.vibmc.network.packetevents.PacketEventsRuntime.initialize();
            // Preload block connections (fences, walls, panes, etc.) from ViaVersion Mappings JSON
            try {
                net.vibmc.world.BlockConnections.get();
            } catch (Exception ex) {
                System.err.println("Failed to preload BlockConnections: " + ex);
            }
            new VibMC(config).start();
        } catch (IOException e) {
            System.err.println("Unable to start vib-MC: " + e.getMessage());
            System.exit(1);
        }
    }

    public static VibMC getInstance() {
        return instance;
    }

    public void start() {
        running = true;
        try {
            networkServer.start(config.address(), config.port());
        } catch (IOException e) {
            logger.severe("Failed to start network server: %s", e);
            running = false;
            return;
        }

        if (!config.onlineMode()) {
            logger.warn("Running in offline mode: player identities are not authenticated. Do not expose this server publicly.");
        } else if (config.useLegacyProxyForwarding()) {
            logger.info("Online mode is delegated to a trusted legacy-compatible BungeeCord/Velocity proxy at %s",
                    config.proxyTrustedAddress());
        } else {
            logger.info("Online mode enabled with encrypted Mojang session authentication");
        }
        pluginManager.loadPlugins("plugins");
        pluginManager.onLoad();
        pluginManager.onEnable();
        pluginsEnabled = true;
        commandManager.startConsole();

        tickThread = new Thread(() -> {
            try {
                tickLoop();
            } finally {
                if (running) logger.severe("Tick thread stopped while the server was still running");
            }
        }, "Server Tick");
        tickThread.setDaemon(true);
        tickThread.start();

        Runtime.getRuntime().addShutdownHook(new Thread(this::stop, "Shutdown Hook"));
        logger.info("vib-MC started on %s:%d (seed %d)", config.address(), config.port(),
                worldManager.getMainWorld().seed());

        try {
            tickThread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            stop();
        }
    }

    private void tickLoop() {
        int autosaveInterval = config.autosaveIntervalTicks();
        while (running) {
            long start = System.currentTimeMillis();
            tickCounter++;
            try {
                drainMainThreadTasks(MAX_MAIN_THREAD_TASKS_PER_TICK);
                if (!running) break;
                pluginManager.fireTickStart();
                for (net.vibmc.world.World world : worldManager.getWorlds()) {
                    world.tick(tickCounter);
                }
                playerManager.tickAll();
                mobManager.tick();
                networkServer.tick();
                pluginManager.fireTickEnd();

                if (automaticSaving && autosaveInterval > 0 && tickCounter % autosaveInterval == 0) {
                    net.vibmc.world.WorldManager.SaveResult saved = worldManager.saveAll();
                    int playersSaved = playerManager.saveAllPlayers();
                    if (saved.chunks() > 0 || saved.entities() > 0 || playersSaved > 0) {
                        logger.info("Autosaved %d chunk(s), %d entity record(s), and %d player(s)",
                                saved.chunks(), saved.entities(), playersSaved);
                    }
                }
                if (tickCounter % 100 == 0) {
                    long keepAlive = System.currentTimeMillis();
                    for (ServerPlayer player : playerManager.getOnlinePlayers()) {
                        player.sendKeepAlive(keepAlive);
                    }
                }
            } catch (Throwable e) {
                // Catching Throwable rather than RuntimeException is deliberate: an Error
                // escaping here used to kill the tick thread outright, leaving the server
                // accepting connections while nothing in the world ever advanced again.
                logger.severe("Unhandled error during tick %d: %s", tickCounter, e);
            }

            long elapsed = System.currentTimeMillis() - start;
            try {
                Thread.sleep(Math.max(1, 50 - elapsed));
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    /**
     * Runs an action on the authoritative server tick thread. Packet listeners and the console
     * use this boundary before touching worlds, entities, inventories, or player collections.
     */
    public boolean executeOnMainThread(Runnable task) {
        if (task == null) throw new IllegalArgumentException("task cannot be null");
        Thread authoritativeThread = tickThread;
        if (Thread.currentThread() == authoritativeThread) {
            task.run();
            return true;
        }
        if (!running) {
            // During shutdown, queue instead of running inline on arbitrary Netty threads.
            // The shutdown thread drains deterministically so disconnect/save callbacks cannot
            // race each other or the final world save.
            int queued = queuedMainThreadTaskCount.incrementAndGet();
            if (queued > MAX_QUEUED_MAIN_THREAD_TASKS) {
                queuedMainThreadTaskCount.decrementAndGet();
                logger.warn("Rejected a main-thread task because the queue reached %d entries",
                        MAX_QUEUED_MAIN_THREAD_TASKS);
                return false;
            }
            mainThreadTasks.add(task);
            return true;
        }
        int queued = queuedMainThreadTaskCount.incrementAndGet();
        if (queued > MAX_QUEUED_MAIN_THREAD_TASKS) {
            queuedMainThreadTaskCount.decrementAndGet();
            logger.warn("Rejected a main-thread task because the queue reached %d entries",
                    MAX_QUEUED_MAIN_THREAD_TASKS);
            return false;
        }
        mainThreadTasks.add(task);
        return true;
    }

    /**
     * Runs cleanup that must not be dropped when the normal main-thread queue is saturated.
     * Disconnect and shutdown-critical state transitions use this path so players do not remain
     * in authoritative collections after the network side has gone away.
     */
    public boolean executeCriticalOnMainThread(Runnable task) {
        if (task == null) throw new IllegalArgumentException("task cannot be null");
        Thread authoritativeThread = tickThread;
        if (Thread.currentThread() == authoritativeThread) {
            task.run();
            return true;
        }
        if (!running) {
            // During shutdown, queue for deterministic drain on the shutdown thread.
            queuedMainThreadTaskCount.incrementAndGet();
            criticalMainThreadTasks.add(task);
            return true;
        }
        queuedMainThreadTaskCount.incrementAndGet();
        criticalMainThreadTasks.add(task);
        return true;
    }

    public boolean isMainThread() {
        return Thread.currentThread() == tickThread;
    }

    private void drainMainThreadTasks(int maximum) {
        for (int completed = 0; completed < maximum; completed++) {
            Runnable task = criticalMainThreadTasks.poll();
            if (task == null) task = mainThreadTasks.poll();
            if (task == null) return;
            queuedMainThreadTaskCount.decrementAndGet();
            try {
                task.run();
            } catch (Throwable error) {
                logger.severe("Unhandled error in main-thread task: %s", error);
            }
        }
    }

    public synchronized void stop() {
        if (!running) {
            return;
        }
        running = false;
        logger.info("Shutting down...");

        Thread thread = tickThread;
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
            try {
                thread.join(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // The tick thread is stopped; keep the shutdown thread as the sole drain owner so
        // disconnect callbacks queued during network shutdown run deterministically before the
        // final save pass.
        tickThread = null;
        drainMainThreadTasks(Integer.MAX_VALUE);

        networkServer.stop();
        drainMainThreadTasks(Integer.MAX_VALUE);
        net.vibmc.network.packetevents.PacketEventsRuntime.terminate();
        if (pluginsEnabled) {
            pluginManager.onDisable();
            pluginsEnabled = false;
        }
        int playersSaved = playerManager.saveAllPlayers();
        net.vibmc.world.WorldManager.SaveResult saved = worldManager.saveAll();
        logger.info("Saved %d chunk(s), %d entity record(s), and %d player(s) to %s", saved.chunks(),
                saved.entities(), playersSaved, worldManager.getMainWorld().storage().worldDir());
        logger.info("vib-MC stopped");
    }

    public boolean isRunning() { return running; }
    public ServerConfig getConfig() { return config; }
    public Logger getLogger() { return logger; }
    public WorldManager getWorldManager() { return worldManager; }
    public PluginManager getPluginManager() { return pluginManager; }
    public PlayerManager getPlayerManager() { return playerManager; }
    public net.vibmc.entity.mob.MobManager getMobManager() { return mobManager; }
    public NetworkServer getNetworkServer() { return networkServer; }
    public CommandManager getCommandManager() { return commandManager; }
    public OperatorManager getOperatorManager() { return operatorManager; }
    public boolean isAutomaticSaving() { return automaticSaving; }
    public void setAutomaticSaving(boolean enabled) { automaticSaving = enabled; }
}
