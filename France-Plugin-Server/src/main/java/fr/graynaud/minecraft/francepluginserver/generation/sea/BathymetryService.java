package fr.graynaud.minecraft.francepluginserver.generation.sea;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.CacheLayer;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import mil.nga.geopackage.BoundingBox;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Sea floor and land elevation of the EMODnet Bathymetry digital terrain model (European Union, free use with
 * attribution), read on its WCS: a grid of 1/16 arc minute (about 115 m by 80 m in France), metres, negative at sea
 * (roadmap 5.1).
 * <p>
 * The raw coverage of each tile is kept in {@code cache/bathymetry_raw/}. Its cells are aligned on the EMODnet grid, so
 * that the grid is known without reading the GeoTIFF tags, and every pixel is interpolated between the 4 nearest cells:
 * neighbouring tiles agree on their shared edge.
 */
public final class BathymetryService {

    private static final String URL = "https://ows.emodnet-bathymetry.eu/wcs?service=WCS&version=2.0.1&request=GetCoverage"
                                      + "&coverageId=emodnet__mean&format=image/tiff";

    /**
     * Cells per degree of the EMODnet grid, whose cell edges fall on whole multiples of 1/960° from 70.5° W and 90° N.
     */
    private static final int CELLS_PER_DEGREE = 960;

    private static final double WEST_EDGE = -70.5;

    private static final double NORTH_EDGE = 90;

    /**
     * Pixels between two exact coordinate conversions: in between, the grid position is interpolated (the projections
     * are smooth, the error is far below a cell).
     */
    private static final int STEP = 16;

    /**
     * Pixels added on each side of a tile: the same as the elevation model, whose smoothing needs them.
     */
    public static final int MARGIN = IgnElevationService.FILTER_SIZE;

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        connectionManager.setDefaultMaxPerRoute(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private static final PerTerritory<BathymetryService> INSTANCES = new PerTerritory<>(BathymetryService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static BathymetryService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private BathymetryService(Territory territory) {
        this.territory = territory;
    }

    /**
     * Cells of the EMODnet grid covering an area: columns {@code [west, east)} counted from {@link #WEST_EDGE}, rows
     * {@code [north, south)} counted from {@link #NORTH_EDGE}.
     */
    private record Cells(int west, int east, int north, int south) {

        int width() {
            return this.east - this.west;
        }

        int height() {
            return this.south - this.north;
        }
    }

    /**
     * Elevation in metres of each pixel of {@code boundingBox} widened by {@link #MARGIN} pixels, row-major from the
     * north-west corner, sampled at the centre of each pixel. 0 everywhere where EMODnet has nothing ({@link Territory#hasEmodnet}).
     */
    public float[] elevations(BoundingBox boundingBox) throws IOException {
        int margin = MARGIN;
        double minX = boundingBox.getMinLongitude() - margin;
        double maxY = boundingBox.getMaxLatitude() + margin;
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()) + 2 * margin;
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()) + 2 * margin;

        if (!this.territory.hasEmodnet()) {
            // Sea level: neither open sea nor deep, until the SHOM coastal model is laid over it
            return new float[width * height];
        }

        Cells cells = cells(minX, maxY - height, minX + width, maxY);
        Raster raster = download(boundingBox, cells);

        // Grid position (fractional cell column and row, from the cell centres) at every STEP pixels
        int nodesX = width / STEP + 2;
        int nodesY = height / STEP + 2;
        double[] columns = new double[nodesX * nodesY];
        double[] rows = new double[nodesX * nodesY];
        for (int j = 0; j < nodesY; j++) {
            for (int i = 0; i < nodesX; i++) {
                double[] wgs84 = this.territory.projection().toWgs84(minX + i * STEP + 0.5, maxY - j * STEP - 0.5);
                columns[j * nodesX + i] = (wgs84[1] - WEST_EDGE) * CELLS_PER_DEGREE - cells.west() - 0.5;
                rows[j * nodesX + i] = (NORTH_EDGE - wgs84[0]) * CELLS_PER_DEGREE - cells.north() - 0.5;
            }
        }

        float[] elevations = new float[width * height];
        for (int y = 0; y < height; y++) {
            int j = y / STEP;
            double v = (y - j * STEP) / (double) STEP;
            for (int x = 0; x < width; x++) {
                int i = x / STEP;
                double u = (x - i * STEP) / (double) STEP;
                int node = j * nodesX + i;
                double column = lerp(columns, node, nodesX, u, v);
                double row = lerp(rows, node, nodesX, u, v);
                elevations[y * width + x] = (float) bilinear(raster, column, row);
            }
        }

        return elevations;
    }

    private static double lerp(double[] values, int node, int nodesX, double u, double v) {
        double top = values[node] * (1 - u) + values[node + 1] * u;
        double bottom = values[node + nodesX] * (1 - u) + values[node + nodesX + 1] * u;
        return top * (1 - v) + bottom * v;
    }

    private static double bilinear(Raster raster, double column, double row) {
        int width = raster.getWidth();
        int height = raster.getHeight();
        int c0 = Math.clamp((long) Math.floor(column), 0, width - 1);
        int r0 = Math.clamp((long) Math.floor(row), 0, height - 1);
        int c1 = Math.min(c0 + 1, width - 1);
        int r1 = Math.min(r0 + 1, height - 1);
        double u = Math.clamp(column - c0, 0, 1);
        double v = Math.clamp(row - r0, 0, 1);

        double top = raster.getSampleFloat(c0, r0, 0) * (1 - u) + raster.getSampleFloat(c1, r0, 0) * u;
        double bottom = raster.getSampleFloat(c0, r1, 0) * (1 - u) + raster.getSampleFloat(c1, r1, 0) * u;
        return top * (1 - v) + bottom * v;
    }

    /**
     * EMODnet cells covering a rectangle of the projection, with one cell more on each side for the interpolation. The corners
     * and the middle of the edges are converted: the meridians and parallels are curves there.
     */
    private Cells cells(double minX, double minY, double maxX, double maxY) {
        double west = Double.MAX_VALUE;
        double east = -Double.MAX_VALUE;
        double south = Double.MAX_VALUE;
        double north = -Double.MAX_VALUE;

        for (double x : new double[]{minX, (minX + maxX) / 2, maxX}) {
            for (double y : new double[]{minY, (minY + maxY) / 2, maxY}) {
                double[] wgs84 = this.territory.projection().toWgs84(x, y);
                west = Math.min(west, wgs84[1]);
                east = Math.max(east, wgs84[1]);
                south = Math.min(south, wgs84[0]);
                north = Math.max(north, wgs84[0]);
            }
        }

        return new Cells((int) Math.floor((west - WEST_EDGE) * CELLS_PER_DEGREE) - 1, (int) Math.ceil((east - WEST_EDGE) * CELLS_PER_DEGREE) + 1,
                         (int) Math.floor((NORTH_EDGE - north) * CELLS_PER_DEGREE) - 1, (int) Math.ceil((NORTH_EDGE - south) * CELLS_PER_DEGREE) + 1);
    }

    private Raster download(BoundingBox boundingBox, Cells cells) throws IOException {
        Path raw = TileCacheUtils.getOrCreate(CacheLayer.BATHYMETRY_RAW.tile(this.territory, boundingBox, "tif"), tempFile -> {
            // A hair inside the cell edges, so that the server returns exactly these cells
            double epsilon = 1e-7;
            String url = URL + String.format(Locale.ROOT, "&subset=Long(%.9f,%.9f)&subset=Lat(%.9f,%.9f)",
                                             WEST_EDGE + (double) cells.west() / CELLS_PER_DEGREE + epsilon,
                                             WEST_EDGE + (double) cells.east() / CELLS_PER_DEGREE - epsilon,
                                             NORTH_EDGE - (double) cells.south() / CELLS_PER_DEGREE + epsilon,
                                             NORTH_EDGE - (double) cells.north() / CELLS_PER_DEGREE - epsilon);

            HTTP_CLIENT.execute(new HttpGet(url), response -> {
                if (response.getCode() != 200) {
                    throw new IOException("EMODnet WCS returned HTTP " + response.getCode());
                }
                try (OutputStream outputStream = Files.newOutputStream(tempFile)) {
                    response.getEntity().writeTo(outputStream);
                }
                return null;
            });

            BufferedImage image;
            try (InputStream inputStream = Files.newInputStream(tempFile)) {
                image = ImageIO.read(inputStream);
            }
            if (image == null || image.getWidth() != cells.width() || image.getHeight() != cells.height()) {
                throw new IOException("EMODnet WCS returned " + (image == null ? "no image" : image.getWidth() + "×" + image.getHeight())
                                      + " cells instead of " + cells.width() + "×" + cells.height() + " for " + url);
            }
        });

        try (InputStream inputStream = Files.newInputStream(raw)) {
            return ImageIO.read(inputStream).getRaster();
        }
    }
}
