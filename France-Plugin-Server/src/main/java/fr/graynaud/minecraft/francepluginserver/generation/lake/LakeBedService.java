package fr.graynaud.minecraft.francepluginserver.generation.lake;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.Raster;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Measured lake beds (roadmap 6.2): the grids of {@code $DATA_PATH/lake_beds/} written by
 * {@code tools/fetch_lake_beds.py} (swissBATHY3D for Lac Léman), bed elevation in decimetres on a Lambert 93 grid. Where a
 * grid covers a still water body, its depth is the water level minus the bed instead of the depth model of
 * {@code WaterGeoPackageService}.
 * <p>
 * Optional: without the folder, no measured bed.
 */
public final class LakeBedService {

    private static final Logger LOGGER = LoggerFactory.getLogger(LakeBedService.class);

    private record Header(double minX, double maxY, double cell, int width, int height) {

        private static final Pattern FIELD = Pattern.compile("\"(\\w+)\"\\s*:\\s*(-?[0-9.]+)");

        /**
         * The flat JSON object written by the script: {"minX": .., "maxY": .., "cell": .., "width": .., "height": ..}.
         */
        static Header parse(String json) {
            java.util.Map<String, Double> values = new java.util.HashMap<>();
            Matcher matcher = FIELD.matcher(json);
            while (matcher.find()) {
                values.put(matcher.group(1), Double.parseDouble(matcher.group(2)));
            }
            return new Header(values.get("minX"), values.get("maxY"), values.get("cell"), values.get("width").intValue(),
                              values.get("height").intValue());
        }
    }

    private record Grid(Header header, Raster raster) {

        boolean covers(double x, double y) {
            return x >= this.header.minX() && x < this.header.minX() + this.header.width() * this.header.cell()
                   && y <= this.header.maxY() && y > this.header.maxY() - this.header.height() * this.header.cell();
        }

        int value(int column, int row) {
            if (column < 0 || row < 0 || column >= this.header.width() || row >= this.header.height()) {
                return 0;
            }
            return this.raster.getSample(column, row, 0);
        }
    }

    private final List<Grid> grids = new ArrayList<>();

    private static final PerTerritory<LakeBedService> INSTANCES = new PerTerritory<>(LakeBedService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static LakeBedService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private LakeBedService(Territory territory) {
        Path folder = DataPaths.getDataPath(territory).resolve("lake_beds");
        if (!Files.isDirectory(folder)) {
            LOGGER.warn("No {}: no measured lake bed (python -I tools/fetch_lake_beds.py, optional)", folder);
            return;
        }

        try (Stream<Path> files = Files.list(folder)) {
            for (Path png : files.filter(file -> file.toString().endsWith(".png")).toList()) {
                Path json = png.resolveSibling(png.getFileName().toString().replace(".png", ".json"));
                Header header = Header.parse(Files.readString(json));
                Raster raster = ImageIO.read(png.toFile()).getRaster();
                this.grids.add(new Grid(header, raster));
                LOGGER.info("Lake bed {}: {}×{} cells of {} m", png.getFileName(), header.width(), header.height(), header.cell());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the lake beds of " + folder, e);
        }
    }

    /**
     * Bed elevation in metres at a Lambert 93 point, bilinear between the four nearest cells; {@code NaN} where no grid
     * has data. A cell without data among the four gives the nearest cell with data instead, so that the bed stays
     * measured up to the edge of the survey.
     */
    public double bed(double x, double y) {
        for (Grid grid : this.grids) {
            if (!grid.covers(x, y)) {
                continue;
            }
            Header header = grid.header();
            double fx = (x - header.minX()) / header.cell() - 0.5;
            double fy = (header.maxY() - y) / header.cell() - 0.5;
            int column = (int) Math.floor(fx);
            int row = (int) Math.floor(fy);
            double tx = fx - column;
            double ty = fy - row;

            int a = grid.value(column, row);
            int b = grid.value(column + 1, row);
            int c = grid.value(column, row + 1);
            int d = grid.value(column + 1, row + 1);
            if (a > 0 && b > 0 && c > 0 && d > 0) {
                return ((a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty) / 10.0;
            }

            int nearest = tx < 0.5 ? (ty < 0.5 ? a : c) : (ty < 0.5 ? b : d);
            if (nearest == 0) {
                nearest = Math.max(Math.max(a, b), Math.max(c, d));
            }
            if (nearest > 0) {
                return nearest / 10.0;
            }
        }
        return Double.NaN;
    }
}
