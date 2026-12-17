package fr.graynaud.minecraft.francepluginserver.generation.karst;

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
 * Underground rivers (roadmap 3.3): each loss of a river (BD TOPO « Perte ») linked to the resurgence it most plausibly
 * feeds, in {@code $DATA_PATH/karst.csv} (written by {@code tools/fetch_karst.py}). Served as is, in JSON, to the
 * plugin, which digs them. Optional file: without it, no underground river.
 */
public final class KarstService {

    private static final Logger LOGGER = LoggerFactory.getLogger(KarstService.class);

    private final String json;

    public static KarstService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (HTTP requests).
     */
    private static final class Holder {

        private static final KarstService INSTANCE = new KarstService();
    }

    private KarstService() {
        Path file = DataPaths.getDataPath().resolve("karst.csv");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no underground river (run tools/fetch_karst.py <data folder>)", file);
            this.json = "{\"rivers\":[]}";
            return;
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        // loss_x,loss_y,loss_z,resurgence_x,resurgence_y,resurgence_z: numbers only, one array per river
        List<String> rivers = lines.subList(Math.min(1, lines.size()), lines.size()).stream()
                                   .filter(line -> !line.isBlank())
                                   .map(line -> "[" + line.trim() + "]")
                                   .toList();
        this.json = "{\"rivers\":[" + String.join(",", rivers) + "]}";
        LOGGER.info("{} underground rivers read from {}", rivers.size(), file);
    }

    /**
     * {@code {"rivers":[[lossX, lossY, lossZ, resurgenceX, resurgenceY, resurgenceZ], ...]}}, Lambert 93 and metres.
     */
    public String json() {
        return this.json;
    }
}
