package fr.graynaud.minecraft.franceplugin.common.places;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.google.gson.Gson;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Place names of the tile server (roadmap 9.1 to 9.3): {@code /place} (what is at a position) and {@code /search}.
 * Blocking calls: run them off the main thread, except for a command that waits for its answer anyway.
 */
public final class PlaceClient {

    private static final String ROOT_URL = "http://localhost:7070/";

    private static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create().build();

    private static final Gson GSON = new Gson();

    /**
     * A named place, x and y in the projection of its territory.
     */
    public record Place(String name, String nature, int x, int y) {

        /**
         * The nature, in lower case, to show after the name; empty for the lieux-dits (their name says enough).
         */
        public String label() {
            return nature == null || "Lieu-dit non habité".equals(nature) ? "" : nature.toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The named point shown at a position, the park and the lake it is in; each may be null.
     */
    public record Here(Place place, Place park, Place lake) {
    }

    private record Results(List<Place> results) {
    }

    private PlaceClient() {
    }

    public static Here at(Territory territory, int x, int y) throws IOException {
        return get("place?territory=" + territory + "&x=" + x + "&y=" + y, Here.class);
    }

    public static List<Place> search(Territory territory, String query) throws IOException {
        Results results = get("search?territory=" + territory + "&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8), Results.class);
        return results == null || results.results() == null ? List.of() : results.results();
    }

    private static <T> T get(String path, Class<T> type) throws IOException {
        return HTTP_CLIENT.execute(new HttpGet(ROOT_URL + path), response -> {
            if (response.getCode() != 200) {
                throw new IOException("Tile server returned HTTP " + response.getCode() + " for " + path);
            }
            return GSON.fromJson(new InputStreamReader(response.getEntity().getContent(), StandardCharsets.UTF_8), type);
        });
    }
}
