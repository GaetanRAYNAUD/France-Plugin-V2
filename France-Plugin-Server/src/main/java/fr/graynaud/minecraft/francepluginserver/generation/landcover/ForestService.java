package fr.graynaud.minecraft.francepluginserver.generation.landcover;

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
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Dominant tree species of the woods (roadmap 7.1), from the IGN BD Forêt V2 (32 types of vegetation formation, mapped
 * from 2006 to 2019). Read through the vector WMS of the Géoplateforme like CORINE: drawn without anti-aliasing, each
 * pixel holds the exact colour of its formation in the default style. The raw PNG of each tile is kept in
 * {@code cache/forest_raw/}.
 * <p>
 * The formations are grouped into the {@code ESSENCE_*} codes (0 to 7) that the plugin turns into Minecraft trees.
 * Mixed forests, poplar groves, heaths and the forests without trees are 0: the plugin keeps its trees by forest
 * nature (BD TOPO) there.
 */
public final class ForestService {

    /**
     * No species: not a forest, mixed broadleaves and conifers, or no data.
     */
    public static final int ESSENCE_NONE = 0;

    /**
     * Oaks (deciduous and evergreen), mixed broadleaves, other broadleaves, black locust.
     */
    public static final int ESSENCE_OAK = 1;

    public static final int ESSENCE_BEECH = 2;

    public static final int ESSENCE_CHESTNUT = 3;

    public static final int ESSENCE_LARCH = 4;

    /**
     * Maritime and Aleppo pines: tall pines with a flat crown.
     */
    public static final int ESSENCE_UMBRELLA_PINE = 5;

    /**
     * Scots, black, laricio, mountain and Swiss stone pines, other pines.
     */
    public static final int ESSENCE_PINE = 6;

    /**
     * Fir, spruce, Douglas fir and the other conifers.
     */
    public static final int ESSENCE_FIR = 7;

    private static final String ROOT_URL = "https://data.geopf.fr/wms-v/ows?SERVICE=WMS&VERSION=1.3.0&REQUEST=GetMap" +
                                           "&LAYERS=LANDCOVER.FORESTINVENTORY.V2&STYLES=&FORMAT=image/png" +
                                           "&FORMAT_OPTIONS=antialias:none";

    /**
     * Colour of each formation in the default style of the layer (GetLegendGraphic), RGB to essence code.
     */
    private static final Map<Integer, Integer> ESSENCES = new HashMap<>();

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        int[][] table = {{0x008C4D, ESSENCE_OAK}, // FF1-00 feuillus purs en îlots
                         {0x004D2E, ESSENCE_OAK}, // FF1G01-01 chênes décidus purs
                         {0x668040, ESSENCE_OAK}, // FF1G06-06 chênes sempervirents purs
                         {0x00FF80, ESSENCE_BEECH}, // FF1-09-09 hêtre pur
                         {0x40FF1C, ESSENCE_CHESTNUT}, // FF1-10-10 châtaignier pur
                         {0x915633, ESSENCE_OAK}, // FF1-14-14 robinier pur
                         {0xAFCA59, ESSENCE_OAK}, // FF1-49-49 autre feuillu pur
                         {0x00D92F, ESSENCE_OAK}, // FF1-00-00 mélange de feuillus
                         {0xCCFFBF, ESSENCE_OAK}, // FO1 forêt ouverte de feuillus purs
                         {0x8080FF, ESSENCE_FIR}, // FF2-00 conifères purs en îlots
                         {0xBF26FF, ESSENCE_UMBRELLA_PINE}, // FF2-51-51 pin maritime pur
                         {0xFF1AFF, ESSENCE_UMBRELLA_PINE}, // FF2-57-57 pin d'Alep pur
                         {0x9926FF, ESSENCE_PINE}, // FF2-52-52 pin sylvestre pur
                         {0x4D33FF, ESSENCE_PINE}, // FF2G53-53 pin laricio ou pin noir pur
                         {0x734DE6, ESSENCE_PINE}, // FF2G58-58 pin à crochets ou pin cembro pur
                         {0xA666FF, ESSENCE_PINE}, // FF2-81-81 autre pin pur
                         {0xD999FF, ESSENCE_PINE}, // FF2-80-80 mélange de pins purs
                         {0x1AE6E6, ESSENCE_FIR}, // FF2G61-61 sapin ou épicéa
                         {0x4D80FF, ESSENCE_LARCH}, // FF2-63-63 mélèze pur
                         {0x3399FF, ESSENCE_FIR}, // FF2-64-64 douglas pur
                         {0x00929F, ESSENCE_FIR}, // FF2-91-91 mélange d'autres conifères
                         {0x59FFFF, ESSENCE_FIR}, // FF2-90-90 autre conifère pur autre que pin
                         {0x404DFF, ESSENCE_FIR}, // FF2-00-00 mélange de conifères
                         {0x99B3CC, ESSENCE_FIR}}; // FO2 forêt ouverte de conifères purs
        for (int[] row : table) {
            ESSENCES.put(row[0], row[1]);
        }

        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        connectionManager.setDefaultMaxPerRoute(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }

    private static final PerTerritory<ForestService> INSTANCES = new PerTerritory<>(ForestService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static ForestService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private ForestService(Territory territory) {
        this.territory = territory;
    }

    /**
     * Essence code (0 to 7) of each pixel of the tile, row 0 at the north; {@link #ESSENCE_NONE} overseas, which the BD Forêt
     * leaves out.
     */
    public byte[][] essences(BoundingBox boundingBox) throws IOException {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());
        if (!this.territory.hasMetropolitanMaps()) {
            return new byte[height][width];
        }

        Path raw = TileCacheUtils.getOrCreate(
                CacheLayer.FOREST_RAW.tile(this.territory, boundingBox, "png"),
                tempFile -> HTTP_CLIENT.execute(new HttpGet(ROOT_URL + "&CRS=" + this.territory.epsg() + "&WIDTH=" + width + "&HEIGHT=" + height + "&BBOX=" + (int) boundingBox.getMinLongitude() +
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
        byte[][] essences = new byte[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = image.getRGB(x, y);
                essences[y][x] = (argb >>> 24) == 0 ? ESSENCE_NONE : ESSENCES.getOrDefault(argb & 0xFFFFFF, ESSENCE_NONE).byteValue();
            }
        }

        return essences;
    }
}
