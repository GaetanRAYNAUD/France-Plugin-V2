package fr.graynaud.minecraft.francepluginserver.generation.geology;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Real mineral deposits (roadmap 4.2): the BRGM « Gisements France » points of {@code $DATA_PATH/deposits.csv} (written by
 * {@code tools/fetch_deposits.py}), for the substances that have a Minecraft ore. Each deposit becomes a disc whose
 * radius grows with its size class; the plugin puts many more veins of that ore under it.
 * <p>
 * Ore codes (blue of the geology tile): 0 none, 1 coal, 2 iron, 3 copper, 4 gold. The other substances (lead, zinc,
 * uranium, fluorite, barite...) have no ore in Minecraft and are left out. Optional file: without it, no deposit.
 */
public final class DepositService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DepositService.class);

    /**
     * Ore code of each BRGM substance code kept.
     */
    private static final Map<String, Integer> ORES = Map.of("Coal", 1, "Fe", 2, "Cu", 3, "Au", 4);

    /**
     * Radius in metres of each size class ({@code taille}): 0 small to 3 very large. The large ones are basins
     * (Lorraine iron and coal) given as one point: a few kilometres stand for them.
     */
    private static final int[] RADII = {200, 500, 3000, 5000};

    private final List<Deposit> deposits = new ArrayList<>();

    private record Deposit(double x, double y, int ore, int radius) {
    }

    private static final PerTerritory<DepositService> INSTANCES = new PerTerritory<>(DepositService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static DepositService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private DepositService(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("deposits.csv");
        if (!Files.exists(file)) {
            LOGGER.warn("No {}: no real mineral deposit (run tools/fetch_deposits.py <data folder>)", file);
            return;
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        for (String line : lines.subList(Math.min(1, lines.size()), lines.size())) {
            // x,y,substance,taille,name: the name may hold commas, it comes last and is not read
            String[] values = line.split(",", 5);
            Integer ore = values.length < 4 ? null : ORES.get(values[2]);
            if (ore == null) {
                continue;
            }

            int size = Math.clamp(Integer.parseInt(values[3]), 0, RADII.length - 1);
            this.deposits.add(new Deposit(Double.parseDouble(values[0]), Double.parseDouble(values[1]), ore, RADII[size]));
        }

        // Largest first: a small deposit inside a basin is painted over it
        this.deposits.sort(Comparator.comparingInt(Deposit::radius).reversed());
        LOGGER.info("{} mineral deposits read from {}", this.deposits.size(), file);
    }

    /**
     * Ore code of each pixel of the tile, row by row from the north-west corner, 0 outside the deposits.
     */
    public int[] ores(BoundingBox boundingBox, int width, int height) {
        int[] ores = new int[width * height];
        double minX = boundingBox.getMinLongitude();
        double maxY = boundingBox.getMaxLatitude();

        for (Deposit deposit : this.deposits) {
            int fromX = Math.max(0, (int) Math.floor(deposit.x() - deposit.radius() - minX));
            int toX = Math.min(width - 1, (int) Math.ceil(deposit.x() + deposit.radius() - minX));
            int fromY = Math.max(0, (int) Math.floor(maxY - deposit.y() - deposit.radius()));
            int toY = Math.min(height - 1, (int) Math.ceil(maxY - deposit.y() + deposit.radius()));
            double radius2 = (double) deposit.radius() * deposit.radius();

            for (int py = fromY; py <= toY; py++) {
                double dy = maxY - py - 0.5 - deposit.y();
                for (int px = fromX; px <= toX; px++) {
                    double dx = minX + px + 0.5 - deposit.x();
                    if (dx * dx + dy * dy <= radius2) {
                        ores[py * width + px] = deposit.ore();
                    }
                }
            }
        }
        return ores;
    }
}
