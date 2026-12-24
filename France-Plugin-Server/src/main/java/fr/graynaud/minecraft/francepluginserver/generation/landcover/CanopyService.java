package fr.graynaud.minecraft.francepluginserver.generation.landcover;

import java.util.Arrays;
import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.CacheLayer;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import mil.nga.geopackage.BoundingBox;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.image.DataBufferFloat;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Height of the vegetation (roadmap 7.2): the canopy height model (MNH) of the IGN LiDAR HD, the difference between the
 * surface and terrain models, read on the WMS-R of the Géoplateforme at one pixel per metre, raw in
 * {@code cache/canopy_raw/}. The LiDAR HD does not cover all of France yet (and some areas are withheld): there the
 * service gives nothing usable and the trees keep their default sizes.
 */
public final class CanopyService {

    private static final String ROOT_URL = "https://data.geopf.fr/wms-r?FORMAT=image/geotiff&SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap&STYLES="
                                           + "&LAYERS=IGNF_LIDAR-HD_MNH_ELEVATION.ELEVATIONGRIDCOVERAGE.";

    /**
     * Values below this are no data.
     */
    private static final float NO_DATA = -1;

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(6);
        connectionManager.setDefaultMaxPerRoute(6);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private static final PerTerritory<CanopyService> INSTANCES = new PerTerritory<>(CanopyService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static CanopyService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private CanopyService(Territory territory) {
        this.territory = territory;
    }

    /**
     * Canopy height of each pixel of {@code boundingBox} in metres, rows from the north, {@code NaN} without data (the
     * LiDAR HD leaves the place or the whole territory out: the trees then keep their default sizes). Fails when the
     * service does not answer: where it has nothing, it does answer, with an image of no-data values.
     */
    public float[][] heights(BoundingBox boundingBox) throws IOException {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());
        if (this.territory.canopyGrid().isEmpty()) {
            return noData(boundingBox);
        }
        float[][] heights = new float[height][width];

        Path file = TileCacheUtils.getOrCreate(CacheLayer.CANOPY_RAW.tile(this.territory, boundingBox, "tif"), tempFile -> HTTP_CLIENT.execute(
                new HttpGet(ROOT_URL + this.territory.canopyGrid().orElseThrow() + "&CRS=" + this.territory.elevationCrs() + "&WIDTH=" + width + "&HEIGHT=" + height + "&BBOX=" + boundingBox.getMinLongitude() + "," + boundingBox.getMinLatitude() + ","
                            + boundingBox.getMaxLongitude() + "," + boundingBox.getMaxLatitude()), response -> {
                    if (response.getCode() != 200) {
                        throw new IOException("IGN WMS returned HTTP " + response.getCode() + " for the canopy");
                    }
                    // An error page kept as the raw file would never be downloaded again
                    String contentType = response.getEntity().getContentType();
                    if (contentType == null || !contentType.startsWith("image/")) {
                        throw new IOException("IGN WMS returned " + contentType + " for the canopy");
                    }
                    try (OutputStream outputStream = Files.newOutputStream(tempFile)) {
                        response.getEntity().writeTo(outputStream);
                    }
                    return null;
                }));

        float[] data;
        try (InputStream inputStream = Files.newInputStream(file)) {
            data = ((DataBufferFloat) ImageIO.read(inputStream).getRaster().getDataBuffer()).getData();
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                float value = data[y * width + x];
                heights[y][x] = value < NO_DATA || Float.isNaN(value) ? Float.NaN : Math.max(0, value);
            }
        }
        return heights;
    }

    /**
     * The heights of a tile without any data.
     */
    public static float[][] noData(BoundingBox boundingBox) {
        float[][] heights = new float[(int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude())]
                [(int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude())];
        for (float[] row : heights) {
            Arrays.fill(row, Float.NaN);
        }
        return heights;
    }
}
