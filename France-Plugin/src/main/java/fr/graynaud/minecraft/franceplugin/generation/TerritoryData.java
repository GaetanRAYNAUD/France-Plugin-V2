package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.Gson;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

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

    private TerritoryData() {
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
            } catch (Exception e) {
                complete = false;
                LOGGER.warn("{} unavailable for {}: {}", url, territory, e.getMessage());
            }
        }
        if (complete) {
            RECEIVED.keySet().removeIf(address -> address.startsWith(url + "?"));
        }
        return complete;
    }
}
