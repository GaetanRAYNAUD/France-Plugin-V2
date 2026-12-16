package fr.graynaud.minecraft.francepluginserver.generation.landcover;

import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import mil.nga.geopackage.BoundingBox;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * CORINE Land Cover 2018 (roadmap 1.5): land cover classes where the BD TOPO says nothing (grasslands, heaths, bare rock,
 * scree, dunes, peat bogs…). Copernicus data produced for France by the SDES, read through the vector WMS of the
 * Géoplateforme: GeoServer draws it without anti-aliasing, so each pixel holds the exact standard colour of its class.
 * <p>
 * The raw PNG of each tile is kept in {@code cache/corine_raw/}, like the elevation model.
 */
public final class CorineLandCoverService {

    private static final String ROOT_URL = "https://data.geopf.fr/wms-v/ows?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
                                           "&LAYERS=CLC_CLC18_BDD_WLD_WM_08-10-2020&STYLES=&CRS=EPSG:2154&FORMAT=image/png" +
                                           "&FORMAT_OPTIONS=antialias:none&WIDTH=";

    /**
     * Standard CORINE colour of each class (SDES colour table), RGB to 3-digit code.
     */
    private static final Map<Integer, Integer> CODES = new HashMap<>();

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        int[][] table = {{111, 230, 0, 77}, {112, 255, 0, 0}, {121, 204, 77, 242}, {122, 204, 0, 0}, {123, 230, 204, 204},
                         {124, 230, 204, 230}, {131, 166, 0, 204}, {132, 166, 77, 0}, {133, 255, 77, 255}, {141, 255, 166, 255},
                         {142, 255, 230, 255}, {211, 255, 255, 168}, {212, 255, 255, 0}, {213, 230, 230, 0}, {221, 230, 128, 0},
                         {222, 242, 166, 77}, {223, 230, 166, 0}, {231, 230, 230, 77}, {241, 255, 230, 166}, {242, 255, 230, 77},
                         {243, 230, 204, 77}, {244, 242, 204, 166}, {311, 128, 255, 0}, {312, 0, 166, 0}, {313, 77, 255, 0},
                         {321, 204, 242, 77}, {322, 166, 255, 128}, {323, 166, 230, 77}, {324, 166, 242, 0}, {331, 230, 230, 230},
                         {332, 204, 204, 204}, {333, 204, 255, 204}, {334, 0, 0, 0}, {335, 166, 230, 204}, {411, 166, 166, 255},
                         {412, 77, 77, 255}, {421, 204, 204, 255}, {422, 230, 230, 255}, {423, 166, 166, 230}, {511, 0, 204, 242},
                         {512, 128, 242, 230}, {521, 0, 255, 166}, {522, 166, 255, 230}, {523, 230, 242, 255}};
        for (int[] row : table) {
            CODES.put(row[1] << 16 | row[2] << 8 | row[3], row[0]);
        }

        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        connectionManager.setDefaultMaxPerRoute(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private final Path rawCache;

    public static CorineLandCoverService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final CorineLandCoverService INSTANCE = new CorineLandCoverService();
    }

    private CorineLandCoverService() {
        this.rawCache = DataPaths.getCachePath().resolve("corine_raw");
        try {
            Files.createDirectories(this.rawCache);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * CORINE code (111 to 523) of each pixel of the tile, row 0 at the north, 0 where there is no data (outside France,
     * unknown colour).
     */
    public short[][] codes(BoundingBox boundingBox) throws IOException {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());
        Path raw = TileCacheUtils.getOrCreate(
                this.rawCache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png"),
                tempFile -> HTTP_CLIENT.execute(new HttpGet(ROOT_URL + width + "&HEIGHT=" + height + "&BBOX=" + (int) boundingBox.getMinLongitude() +
                                                            "," + (int) boundingBox.getMinLatitude() + "," + (int) boundingBox.getMaxLongitude() +
                                                            "," + (int) boundingBox.getMaxLatitude()), response -> {
                    String type = response.getEntity().getContentType();
                    if (response.getCode() != 200 || type == null || !type.startsWith("image/png")) {
                        throw new IOException("Géoplateforme WMS returned HTTP " + response.getCode() + " " + type);
                    }
                    try (OutputStream outputStream = Files.newOutputStream(tempFile)) {
                        response.getEntity().writeTo(outputStream);
                    }
                    return null;
                }));

        BufferedImage image = ImageIO.read(raw.toFile());
        short[][] codes = new short[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = image.getRGB(x, y);
                codes[y][x] = (argb >>> 24) == 0 ? 0 : CODES.getOrDefault(argb & 0xFFFFFF, 0).shortValue();
            }
        }

        return codes;
    }
}
