package fr.graynaud.minecraft.francepluginserver.generation.archaeology;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Archaeological sites (roadmap 11.7) of the Mérimée base of the Ministry of Culture, in {@code $DATA_PATH/archaeology.csv}
 * (written by {@code tools/fetch_archaeology.py}): megaliths, oppida, decorated caves, Gallo-Roman villas and theatres.
 * Served as is, in JSON, to the plugin, which buries suspicious gravel and sand there. Optional file: without it, no
 * site.
 */
public final class ArchaeologyService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ArchaeologyService.class);

    private final String json;

    private static final PerTerritory<ArchaeologyService> INSTANCES = new PerTerritory<>(ArchaeologyService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static ArchaeologyService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private ArchaeologyService(Territory territory) {
        this.json = "{\"sites\":[" + sites(territory) + "]}";
    }

    /**
     * The sites of {@code archaeology.csv}, one JSON array each: {@code [x, y, period]}, period 0 for Prehistory and
     * Protohistory, 1 for Antiquity, 2 for later or undated.
     */
    private static String sites(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("archaeology.csv");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no archaeological site (run tools/fetch_archaeology.py <data folder>)", file);
            return "";
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        // x,y,period: numbers only
        List<String> sites = lines.subList(Math.min(1, lines.size()), lines.size()).stream()
                                  .filter(line -> !line.isBlank())
                                  .map(line -> "[" + line.trim() + "]")
                                  .toList();
        LOGGER.info("{} archaeological sites read from {}", sites.size(), file);
        return String.join(",", sites);
    }

    /**
     * {@code {"sites":[[x, y, period], ...]}}, metres in the projection of the territory.
     */
    public String json() {
        return this.json;
    }
}
