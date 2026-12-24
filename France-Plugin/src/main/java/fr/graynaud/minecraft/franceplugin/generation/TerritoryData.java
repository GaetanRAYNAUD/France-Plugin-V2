package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.Gson;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileUnavailableException;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileWait;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.bukkit.Bukkit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Lists that the tile server gives once for a whole territory (caves, remarkable trees, archaeological sites).
 */
final class TerritoryData {

    private static final Logger LOGGER = LoggerFactory.getLogger(TerritoryData.class);

    /**
     * Answers already received by address, kept until every territory has given its own: only the missing ones are asked
     * again.
     */
    private static final Map<String, Object> RECEIVED = new ConcurrentHashMap<>();

    private static final long WARN_MILLIS = 60_000;

    /**
     * When the last warning was logged, by address and territory.
     */
    private static final Map<String, Long> WARNED = new ConcurrentHashMap<>();

    private TerritoryData() {
    }

    /**
     * A whole list: a generation thread waits for it, as for the tiles, or the caves and trees of the chunks laid in the
     * meantime would be missing for good.
     *
     * @param list    loads the list, {@code null} while a territory is missing; called again until it is complete
     * @param partial what was read so far, all that the main thread gets
     */
    static <T> T whole(String name, Supplier<T> list, Supplier<T> partial) {
        try {
            return TileWait.read(name, () -> {
                T whole = list.get();
                if (whole == null) {
                    throw new IOException("list incomplete");
                }
                return whole;
            });
        } catch (TileUnavailableException e) {
            if (Bukkit.isPrimaryThread()) {
                return partial.get();
            }
            throw e;
        }
    }

    /**
     * Once in a while only: a missing list is asked again every few seconds.
     */
    private static void warn(String url, String territory, Exception e) {
        long now = System.currentTimeMillis();
        String key = url + "?" + territory;
        Long before = WARNED.get(key);
        if (before == null || now - before >= WARN_MILLIS) {
            WARNED.put(key, now);
            LOGGER.warn("{} unavailable for {}: {}", url, territory, e.getMessage());
        }
    }

    /**
     * Reads {@code url} for every territory that is ready. A territory that fails does not take the others down with it.
     *
     * @return whether every territory answered; otherwise what was read stands, and the caller asks again later
     */
    static <T> boolean read(CloseableHttpClient client, String url, Class<T> type, BiConsumer<Territory, T> consumer) {
        boolean complete = true;
        for (Territory territory : Territory.ready()) {
            String address = url + "?territory=" + territory;
            try {
                T data = type.cast(RECEIVED.get(address));
                if (data == null) {
                    data = client.execute(new HttpGet(address), response -> {
                        if (response.getCode() >= 400 && response.getCode() < 500) {
                            // Refused for good: asking again is no use, the territory goes without
                            warn(url, territory.toString(), new IOException("Tile server returned HTTP " + response.getCode()));
                            return new Gson().fromJson("{}", type);
                        }
                        if (response.getCode() != 200) {
                            throw new IOException("Tile server returned HTTP " + response.getCode());
                        }
                        return new Gson().fromJson(new InputStreamReader(response.getEntity().getContent(), StandardCharsets.UTF_8), type);
                    });
                }
                if (data != null) {
                    RECEIVED.put(address, data);
                    consumer.accept(territory, data);
                }
            } catch (ConnectException e) {
                // No tile server at all: the other territories would fail too
                warn(url, "every territory", e);
                return false;
            } catch (Exception e) {
                complete = false;
                warn(url, territory.toString(), e);
            }
        }
        if (complete) {
            RECEIVED.keySet().removeIf(address -> address.startsWith(url + "?"));
        }
        return complete;
    }
}
