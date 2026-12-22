package fr.graynaud.minecraft.francepluginserver.generation.karst;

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
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Underground rivers (roadmap 3.3) and cave entrances (3.1): each loss of a river (BD TOPO « Perte ») linked to the resurgence it most plausibly
 * feeds, in {@code $DATA_PATH/karst.csv} (written by {@code tools/fetch_karst.py}). Served as is, in JSON, to the
 * plugin, which digs them. Optional file: without it, no underground river.
 */
public final class KarstService {

    private static final Logger LOGGER = LoggerFactory.getLogger(KarstService.class);

    private final String json;

    private static final PerTerritory<KarstService> INSTANCES = new PerTerritory<>(KarstService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static KarstService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private KarstService(Territory territory) {
        String rivers = rivers(territory);
        String entrances = entrances(territory);
        this.json = "{\"rivers\":[" + rivers + "],\"entrances\":[" + entrances + "]}";
    }

    /**
     * The rivers of {@code karst.csv}, one JSON array each: {@code [lossX, lossY, lossZ, resurgenceX, resurgenceY,
     * resurgenceZ]}.
     */
    private static String rivers(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("karst.csv");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no underground river (run tools/fetch_karst.py <data folder>)", file);
            return "";
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        // loss_x,loss_y,loss_z,resurgence_x,resurgence_y,resurgence_z: numbers only
        List<String> rivers = lines.subList(Math.min(1, lines.size()), lines.size()).stream()
                                   .filter(line -> !line.isBlank())
                                   .map(line -> "[" + line.trim() + "]")
                                   .toList();
        LOGGER.info("{} underground rivers read from {}", rivers.size(), file);
        return String.join(",", rivers);
    }

    /**
     * Natural cave entrances (roadmap 3.1) of {@code detail_orographique}, one JSON array each: {@code [x, y, kind]},
     * kind 0 for a cave (« Grotte »), 1 for a pothole (« Gouffre », « Aven »). The cellars and mushroom farms
     * (« Cave ») are man-made, the natural arches (« Fenêtre ») are no entrance: both left out.
     */
    private static String entrances(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("detail_orographique.gpkg");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no cave entrance (BD TOPO layer detail_orographique, optional)", file);
            return "";
        }

        List<String> entrances = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT t.nature, (r.minx + r.maxx) / 2, (r.miny + r.maxy) / 2 FROM detail_orographique t "
                                                     + "JOIN rtree_detail_orographique_geometrie r ON r.id = t.fid WHERE t.nature IN ('Grotte', 'Gouffre') "
                                                     + "AND (t.nature_detaillee IS NULL OR t.nature_detaillee NOT IN ('Cave', 'Fenêtre'))")) {
            while (rows.next()) {
                entrances.add("[" + Math.round(rows.getDouble(2)) + "," + Math.round(rows.getDouble(3)) + "," + ("Gouffre".equals(rows.getString(1)) ? 1 : 0) + "]");
            }
        } catch (SQLException e) {
            // A file slimmed before nature_detaillee was kept: rerun tools/slim_geopackages.py
            throw new IllegalStateException("Cannot read the cave entrances of " + file + ": " + e.getMessage(), e);
        }
        LOGGER.info("{} cave entrances read from {}", entrances.size(), file);
        return String.join(",", entrances);
    }

    /**
     * {@code {"rivers":[[lossX, lossY, lossZ, resurgenceX, resurgenceY, resurgenceZ], ...], "entrances":[[x, y, kind], ...]}},
     * in the projection of the territory, metres.
     */
    public String json() {
        return this.json;
    }
}
