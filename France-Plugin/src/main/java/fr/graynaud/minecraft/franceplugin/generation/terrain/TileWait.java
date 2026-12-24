package fr.graynaud.minecraft.franceplugin.generation.terrain;

import ca.spottedleaf.moonrise.common.util.MoonriseCommon;
import com.mojang.logging.LogUtils;
import fr.graynaud.minecraft.franceplugin.FrancePlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.function.Supplier;

/**
 * Has the chunk generation wait for a tile that the tile server cannot give for now (an IGN service down, the tile server
 * stopped) instead of laying default values, which the world would keep for good.
 * <p>
 * The main thread never waits: the server would freeze, then be killed by the watchdog. Neither does the code run by
 * {@link #withoutWaiting}.
 */
public final class TileWait {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Pauses between two tries, in seconds; the last one again and again.
     */
    private static final int[] PAUSES = {1, 2, 5, 10};

    /**
     * An outage shorter than this is not announced, in milliseconds.
     */
    private static final long ANNOUNCED_AFTER = 5_000;

    /**
     * Time left to the server, once the plugin is disabled, to stop its chunk system before the waiting threads give up,
     * in milliseconds: the generation they abandon is an error for it, and it must not start the next ones.
     */
    private static final long STOP_DELAY = 3_000;

    /**
     * Most threads the chunk system is given during an outage. They sleep, but past this number even the chunks that exist
     * stop loading: their light goes through the same queue as the generation.
     */
    private static final int MAX_WORKERS = 1024;

    private static final Object LOCK = new Object();

    private static final ThreadLocal<Boolean> NO_WAIT = ThreadLocal.withInitial(() -> false);

    private static volatile boolean stopping;

    /**
     * Threads waiting for a tile, and since when there is one.
     */
    private static int waiting;

    private static long since;

    private static boolean announced;

    /**
     * Threads of the chunk system outside outages, 0 until it is known.
     */
    private static int workers;

    private TileWait() {
    }

    /**
     * Runs {@code reader}, whose readings of tiles fail at once when the tile server cannot answer.
     *
     * @throws TileUnavailableException when a tile could not be read
     */
    public static <T> T withoutWaiting(Supplier<T> reader) {
        boolean before = NO_WAIT.get();
        NO_WAIT.set(true);
        try {
            return reader.get();
        } finally {
            NO_WAIT.set(before);
        }
    }

    /**
     * Reads something of the tile server, again and again until it answers if this thread may wait.
     *
     * @param what    its name, for the messages
     * @param attempt fails with an {@link IOException} when another try may succeed; another failure is final
     * @throws TileUnavailableException when this thread may not wait
     * @throws IllegalStateException    when the server stops: the chunk is left as it was, and generated at the next start
     */
    public static <T> T read(String what, Attempt<T> attempt) {
        boolean waited = false;
        try {
            for (int tries = 0; ; tries++) {
                try {
                    return attempt.read();
                } catch (IOException e) {
                    if (NO_WAIT.get() || Bukkit.isPrimaryThread()) {
                        throw new TileUnavailableException("No " + what + ": " + e.getMessage(), e);
                    }
                    if (!waited) {
                        waited = true;
                        begin();
                    }
                    await(tries, what, e);
                }
            }
        } finally {
            if (waited) {
                end();
            }
        }
    }

    @FunctionalInterface
    public interface Attempt<T> {

        T read() throws IOException;
    }

    static boolean isWithoutWaiting() {
        return NO_WAIT.get();
    }

    /**
     * The pause after a failed try, in milliseconds, {@code attempt} counted from 0.
     */
    static long pause(int attempt) {
        return PAUSES[Math.min(attempt, PAUSES.length - 1)] * 1000L;
    }

    private static void begin() {
        synchronized (LOCK) {
            if (waiting++ == 0) {
                since = System.currentTimeMillis();
            }
            adjustWorkers();
        }
    }

    private static void await(int attempt, String tile, Throwable cause) {
        long end = System.currentTimeMillis() + pause(attempt);
        synchronized (LOCK) {
            if (!announced && System.currentTimeMillis() - since >= ANNOUNCED_AFTER) {
                announced = true;
                LOGGER.warn("Generation waiting, no answer for the {}: {}", tile, cause.getMessage());
                tellPlayers(Component.text("Génération en attente : données du terrain indisponibles", NamedTextColor.YELLOW));
            }
            try {
                for (long left = end - System.currentTimeMillis(); left > 0 && !stopping; left = end - System.currentTimeMillis()) {
                    LOCK.wait(left);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for the " + tile, e);
            }
        }
        if (stopping) {
            try {
                Thread.sleep(STOP_DELAY);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException("The server stops while the generation waits for the " + tile + ": the chunk will be generated at the next start");
        }
    }

    private static void end() {
        synchronized (LOCK) {
            if (--waiting > 0) {
                return;
            }
            adjustWorkers();
            if (announced) {
                announced = false;
                if (!stopping) {
                    LOGGER.info("Generation resumed after {} s", (System.currentTimeMillis() - since) / 1000);
                    tellPlayers(Component.text("Génération reprise", NamedTextColor.GREEN));
                }
            }
        }
    }

    /**
     * Releases the threads that wait. To call when the plugin is disabled.
     */
    public static void stop() {
        synchronized (LOCK) {
            stopping = true;
            LOCK.notifyAll();
        }
    }

    /**
     * One more thread of the chunk system for each one that waits: it has few of them, which also load the chunks that
     * exist, and all of them waiting would freeze the whole world.
     */
    private static void adjustWorkers() {
        if (stopping) {
            return;
        }
        try {
            if (workers == 0) {
                workers = MoonriseCommon.WORKER_POOL.getCoreThreads().length;
            }
            // Back to the usual number only once nobody waits: threads are not stopped and started at every tile
            if (waiting == 0) {
                MoonriseCommon.WORKER_POOL.adjustThreadCount(workers);
            } else if (workers + waiting <= MAX_WORKERS && workers + waiting > MoonriseCommon.WORKER_POOL.getCoreThreads().length) {
                MoonriseCommon.WORKER_POOL.adjustThreadCount(workers + waiting);
            }
        } catch (LinkageError | RuntimeException e) {
            LOGGER.warn("Cannot change the number of threads of the chunk system: {}", e.toString());
        }
    }

    private static void tellPlayers(Component message) {
        Plugin plugin = JavaPlugin.getPlugin(FrancePlugin.class);
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> Bukkit.getOnlinePlayers().forEach(player -> player.sendMessage(message)));
        }
    }
}
