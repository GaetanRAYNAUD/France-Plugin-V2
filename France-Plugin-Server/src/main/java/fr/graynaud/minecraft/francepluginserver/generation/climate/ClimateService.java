package fr.graynaud.minecraft.francepluginserver.generation.climate;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Annual mean temperature anywhere in metropolitan France (roadmap 1.4), from the Météo-France 1991-2020 station normals
 * in {@code $DATA_PATH/climate_stations.csv} (written by {@code tools/fetch_climate.py}).
 * <p>
 * Each station temperature is brought down to sea level with a fixed lapse rate, the sea-level field is interpolated
 * between the nearest stations (inverse distance weighting), then brought back up to the altitude of the pixel. The
 * valleys and summits are therefore as cold as their altitude, and a massif's own climate (warmer Pyrenees, colder Jura)
 * moves its tree line and its snow line.
 */
public final class ClimateService {

    /**
     * Temperature drop per metre of altitude (°C). 6 °C per km, between the 6.5 of the standard atmosphere and the 5 to 5.5
     * measured on yearly means in the Alps.
     */
    public static final double LAPSE_RATE = 0.006;

    /**
     * Stations used for each interpolated point.
     */
    private static final int NEIGHBOURS = 6;

    /**
     * Spacing in pixels of the grid on which the sea-level temperature is interpolated; pixels in between are bilinear.
     * The field varies over tens of kilometres, the altitude correction is applied per pixel.
     */
    private static final int GRID = 64;

    private final double[] x;

    private final double[] y;

    private final double[] seaLevel;

    private final double[] precipitation;

    private static final PerTerritory<ClimateService> INSTANCES = new PerTerritory<>(ClimateService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static ClimateService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private ClimateService(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("climate_stations.csv");
        List<String> lines;
        try {
            lines = Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing " + file + ": run tools/fetch_climate.py <data folder>", e);
        }

        List<String[]> rows = lines.stream().skip(1).filter(line -> !line.isBlank()).map(line -> line.split(";", -1)).toList();
        if (rows.isEmpty()) {
            throw new IllegalStateException(file + " holds no station: rerun tools/fetch_climate.py");
        }

        this.x = new double[rows.size()];
        this.y = new double[rows.size()];
        this.seaLevel = new double[rows.size()];
        this.precipitation = new double[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            String[] row = rows.get(i);
            this.x[i] = Double.parseDouble(row[1]);
            this.y[i] = Double.parseDouble(row[2]);
            this.seaLevel[i] = Double.parseDouble(row[4]) + LAPSE_RATE * Double.parseDouble(row[3]);
            this.precipitation[i] = Double.parseDouble(row[5]);
        }
    }

    /**
     * Sea-level annual mean temperature (°C) of each pixel of the tile, row 0 at the north like the PNG tiles. Add
     * {@code -LAPSE_RATE * altitude} to get the temperature on the ground.
     */
    public float[][] seaLevelTemperature(BoundingBox boundingBox) {
        return field(boundingBox, this.seaLevel);
    }

    /**
     * Annual precipitation (mm) of each pixel of the tile, row 0 at the north, interpolated between the stations without
     * any altitude correction (roadmap 7.7: wet and dry undergrowth).
     */
    public float[][] precipitation(BoundingBox boundingBox) {
        return field(boundingBox, this.precipitation);
    }

    private float[][] field(BoundingBox boundingBox, double[] values) {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());
        int columns = Math.ceilDiv(width, GRID) + 1;
        int rows = Math.ceilDiv(height, GRID) + 1;
        double[][] grid = new double[rows][columns];

        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                grid[row][column] = interpolate(boundingBox.getMinLongitude() + column * GRID, boundingBox.getMaxLatitude() - row * GRID, values);
            }
        }

        float[][] temperature = new float[height][width];
        for (int py = 0; py < height; py++) {
            int row = py / GRID;
            double fy = (py % GRID) / (double) GRID;
            for (int px = 0; px < width; px++) {
                int column = px / GRID;
                double fx = (px % GRID) / (double) GRID;
                double top = grid[row][column] * (1 - fx) + grid[row][column + 1] * fx;
                double bottom = grid[row + 1][column] * (1 - fx) + grid[row + 1][column + 1] * fx;
                temperature[py][px] = (float) (top * (1 - fy) + bottom * fy);
            }
        }

        return temperature;
    }

    /**
     * Inverse squared distance weighting of the {@link #NEIGHBOURS} nearest stations.
     */
    double interpolate(double px, double py) {
        return interpolate(px, py, this.seaLevel);
    }

    private double interpolate(double px, double py, double[] values) {
        int[] nearest = new int[NEIGHBOURS];
        double[] distances = new double[NEIGHBOURS];
        Arrays.fill(distances, Double.MAX_VALUE);

        for (int i = 0; i < this.x.length; i++) {
            double dx = this.x[i] - px;
            double dy = this.y[i] - py;
            double distance = dx * dx + dy * dy;
            if (distance < distances[NEIGHBOURS - 1]) {
                int j = NEIGHBOURS - 1;
                while (j > 0 && distances[j - 1] > distance) {
                    distances[j] = distances[j - 1];
                    nearest[j] = nearest[j - 1];
                    j--;
                }
                distances[j] = distance;
                nearest[j] = i;
            }
        }

        double sum = 0;
        double weights = 0;
        for (int j = 0; j < NEIGHBOURS && distances[j] != Double.MAX_VALUE; j++) {
            if (distances[j] < 1) {
                return values[nearest[j]];
            }
            double weight = 1 / distances[j];
            sum += weight * values[nearest[j]];
            weights += weight;
        }

        return sum / weights;
    }
}
