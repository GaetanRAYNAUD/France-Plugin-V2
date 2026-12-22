package fr.graynaud.minecraft.francepluginserver.generation.sea;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import mil.nga.geopackage.BoundingBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.Raster;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Coastal topo-bathymetric models of the SHOM (roadmap 5.2): the grids of {@code $DATA_PATH/coastal_dems/} written by
 * {@code tools/fetch_coastal_dems.py}, one per zone (Pas-de-Calais, golfe normand-breton, Morbihan, Pertuis charentais,
 * Gironde, Arcachon, Saint-Jean-de-Luz…), 20 m (5 or 10 m around some ports) on a WGS84 grid, metres above mean sea
 * level. Where they have data they replace the coarser EMODnet model (about 115 m): sand banks, channels and rocky
 * shoals of the shallow sea get their real shape.
 * <p>
 * Over the last {@value #BLEND} cells before the edge of a grid's data, its elevation is blended with EMODnet's, so that
 * no step marks the edge. Where two overlap (Île de Ré inside the Pertuis, Saint-Malo inside the golfe normand-breton,
 * Boulogne inside the Pas-de-Calais), the finer grid is laid over the coarser one and fades into it the same way.
 * <p>
 * Optional: without the folder, EMODnet everywhere.
 */
public final class CoastalDemService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CoastalDemService.class);

    /**
     * Stored value = decimetres + OFFSET, 0 without data: must match {@code tools/fetch_coastal_dems.py}.
     */
    private static final int OFFSET = 20_000;

    /**
     * Cells over which a grid fades into EMODnet at the edge of its data: about 200 m at 20 m.
     */
    static final int BLEND = 10;

    /**
     * Pixels between two exact coordinate conversions, as in {@link BathymetryService}.
     */
    private static final int STEP = 16;

    private record Header(double west, double north, double cell, int width, int height) {

        private static final Pattern FIELD = Pattern.compile("\"(\\w+)\"\\s*:\\s*(-?[0-9.eE+-]+)");

        /**
         * The flat JSON object written by the script: {"west": .., "north": .., "cell": .., "width": .., "height": ..}.
         */
        static Header parse(String json) {
            Map<String, Double> values = new HashMap<>();
            Matcher matcher = FIELD.matcher(json);
            while (matcher.find()) {
                values.put(matcher.group(1), Double.parseDouble(matcher.group(2)));
            }
            return new Header(values.get("west"), values.get("north"), values.get("cell"), values.get("width").intValue(),
                              values.get("height").intValue());
        }

        double east() {
            return this.west + this.width * this.cell;
        }

        double south() {
            return this.north - this.height * this.cell;
        }
    }

    /**
     * @param edge cells to the nearest cell without data (city-block distance), capped at {@link #BLEND}
     */
    private record Grid(String name, Header header, Raster raster, byte[] edge) {

        int value(int column, int row) {
            if (column < 0 || row < 0 || column >= this.header.width() || row >= this.header.height()) {
                return 0;
            }
            return this.raster.getSample(column, row, 0);
        }

        int edge(int column, int row) {
            return this.edge[row * this.header.width() + column];
        }
    }

    private final List<Grid> grids = new ArrayList<>();

    private static final PerTerritory<CoastalDemService> INSTANCES = new PerTerritory<>(CoastalDemService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static CoastalDemService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private CoastalDemService(Territory territory) {
        this.territory = territory;
        Path folder = DataPaths.getDataPath(territory).resolve("coastal_dems");
        if (!Files.isDirectory(folder)) {
            LOGGER.warn("No {}: EMODnet alone for the sea floor (python -I tools/fetch_coastal_dems.py, optional)", folder);
            return;
        }

        try (Stream<Path> files = Files.list(folder)) {
            for (Path png : files.filter(file -> file.toString().endsWith(".png")).toList()) {
                Path json = png.resolveSibling(png.getFileName().toString().replace(".png", ".json"));
                Header header = Header.parse(Files.readString(json));
                Raster raster = ImageIO.read(png.toFile()).getRaster();
                String name = png.getFileName().toString().replace(".png", "");
                this.grids.add(new Grid(name, header, raster, edges(header, raster)));
                LOGGER.info("Coastal model {}: {}×{} cells of {}°", name, header.width(), header.height(), header.cell());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the coastal models of " + folder, e);
        }
        // Coarsest first: a finer grid is laid over it, and fades into it at its own edge
        this.grids.sort(Comparator.comparingDouble((Grid grid) -> grid.header().cell()).reversed());
    }

    /**
     * City-block distance of every cell to the nearest cell without data (or outside the grid), capped at
     * {@link #BLEND}: two passes of a chamfer transform.
     */
    private static byte[] edges(Header header, Raster raster) {
        int width = header.width();
        int height = header.height();
        byte[] edge = new byte[width * height];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                int i = row * width + column;
                if (raster.getSample(column, row, 0) == 0) {
                    continue;
                }
                int up = row > 0 ? edge[i - width] : 0;
                int left = column > 0 ? edge[i - 1] : 0;
                edge[i] = (byte) Math.min(BLEND, Math.min(up, left) + 1);
            }
        }
        for (int row = height - 1; row >= 0; row--) {
            for (int column = width - 1; column >= 0; column--) {
                int i = row * width + column;
                if (edge[i] == 0) {
                    continue;
                }
                int down = row < height - 1 ? edge[i + width] : 0;
                int right = column < width - 1 ? edge[i + 1] : 0;
                edge[i] = (byte) Math.min(edge[i], Math.min(down, right) + 1);
            }
        }
        return edge;
    }

    /**
     * Replaces, in {@code elevations} (metres, laid out as {@link BathymetryService#elevations}: the tile widened by
     * {@link BathymetryService#MARGIN} pixels, row-major from the north-west), the pixels that a coastal model covers.
     *
     * @return for each pixel, whether a coastal model gives its elevation in full (not faded into EMODnet); {@code null}
     * when no model touches the tile
     */
    public boolean[] overlay(BoundingBox boundingBox, float[] elevations) {
        if (this.grids.isEmpty()) {
            return null;
        }

        int margin = BathymetryService.MARGIN;
        double minX = boundingBox.getMinLongitude() - margin;
        double maxY = boundingBox.getMaxLatitude() + margin;
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * margin;
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * margin;

        int nodesX = width / STEP + 2;
        int nodesY = height / STEP + 2;
        double[] latitudes = new double[nodesX * nodesY];
        double[] longitudes = new double[nodesX * nodesY];
        double south = Double.MAX_VALUE;
        double north = -Double.MAX_VALUE;
        double west = Double.MAX_VALUE;
        double east = -Double.MAX_VALUE;
        for (int j = 0; j < nodesY; j++) {
            for (int i = 0; i < nodesX; i++) {
                double[] wgs84 = this.territory.projection().toWgs84(minX + i * STEP + 0.5, maxY - j * STEP - 0.5);
                latitudes[j * nodesX + i] = wgs84[0];
                longitudes[j * nodesX + i] = wgs84[1];
                south = Math.min(south, wgs84[0]);
                north = Math.max(north, wgs84[0]);
                west = Math.min(west, wgs84[1]);
                east = Math.max(east, wgs84[1]);
            }
        }

        List<Grid> touching = new ArrayList<>();
        for (Grid grid : this.grids) {
            Header header = grid.header();
            if (header.west() < east && header.east() > west && header.south() < north && header.north() > south) {
                touching.add(grid);
            }
        }
        if (touching.isEmpty()) {
            return null;
        }

        boolean[] measured = new boolean[width * height];

        for (int y = 0; y < height; y++) {
            int j = y / STEP;
            double v = (y - j * STEP) / (double) STEP;
            for (int x = 0; x < width; x++) {
                int i = x / STEP;
                double u = (x - i * STEP) / (double) STEP;
                int node = j * nodesX + i;
                double latitude = lerp(latitudes, node, nodesX, u, v);
                double longitude = lerp(longitudes, node, nodesX, u, v);
                int pixel = y * width + x;
                for (Grid grid : touching) {
                    double weight = this.territory.hasEmodnet() ? blend(grid, latitude, longitude, elevations, pixel)
                                                                : lay(grid, latitude, longitude, elevations, pixel);
                    if (weight > 0) {
                        measured[pixel] = weight >= 1;
                    }
                }
            }
        }
        return measured;
    }

    /**
     * Blends the grid's elevation into the pixel when the four cells around the point have data.
     *
     * @return the weight of the grid, 0 where it has no data, 1 away from the edge of its data
     */
    private static double blend(Grid grid, double latitude, double longitude, float[] elevations, int pixel) {
        Header header = grid.header();
        double fx = (longitude - header.west()) / header.cell() - 0.5;
        double fy = (header.north() - latitude) / header.cell() - 0.5;
        int column = (int) Math.floor(fx);
        int row = (int) Math.floor(fy);
        int a = grid.value(column, row);
        int b = grid.value(column + 1, row);
        int c = grid.value(column, row + 1);
        int d = grid.value(column + 1, row + 1);
        if (a == 0 || b == 0 || c == 0 || d == 0) {
            return 0;
        }

        double tx = fx - column;
        double ty = fy - row;
        double metres = (((a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty) - OFFSET) / 10.0;
        int edge = Math.min(Math.min(grid.edge(column, row), grid.edge(column + 1, row)),
                            Math.min(grid.edge(column, row + 1), grid.edge(column + 1, row + 1)));
        double weight = (double) edge / BLEND;
        elevations[pixel] = (float) (metres * weight + elevations[pixel] * (1 - weight));
        return weight;
    }

    /**
     * Lays the grid where there is no EMODnet to fade into: in full up to the last cell with data, from those of the four cells
     * around the point that have some. It only fades at the border of its rectangle, into the coarser grid below.
     *
     * @return the weight of the grid, 0 where it has no data, 1 away from its border
     */
    private static double lay(Grid grid, double latitude, double longitude, float[] elevations, int pixel) {
        Header header = grid.header();
        double fx = (longitude - header.west()) / header.cell() - 0.5;
        double fy = (header.north() - latitude) / header.cell() - 0.5;
        int column = (int) Math.floor(fx);
        int row = (int) Math.floor(fy);
        double tx = fx - column;
        double ty = fy - row;

        double sum = 0;
        double weights = 0;
        for (int i = 0; i < 4; i++) {
            int value = grid.value(column + i % 2, row + i / 2);
            if (value != 0) {
                double share = (i % 2 == 0 ? 1 - tx : tx) * (i / 2 == 0 ? 1 - ty : ty);
                sum += share * (value - OFFSET) / 10.0;
                weights += share;
            }
        }
        if (weights <= 0) {
            return 0;
        }
        double border = Math.min(Math.min(fx, header.width() - 1 - fx), Math.min(fy, header.height() - 1 - fy));
        double weight = Math.clamp(border / BLEND, 0, 1);
        elevations[pixel] = (float) (sum / weights * weight + elevations[pixel] * (1 - weight));
        return weight;
    }

    private static double lerp(double[] values, int node, int nodesX, double u, double v) {
        double top = values[node] * (1 - u) + values[node + 1] * u;
        double bottom = values[node + nodesX] * (1 - u) + values[node + nodesX + 1] * u;
        return top * (1 - v) + bottom * v;
    }
}
