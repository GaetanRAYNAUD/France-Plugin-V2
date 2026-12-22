package fr.graynaud.minecraft.francepluginserver.generation.geology;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.generation.CacheLayer;
import fr.graynaud.minecraft.francepluginserver.generation.TileCacheUtils;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.geojson.Feature;
import mil.nga.sf.geojson.FeatureConverter;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

import java.awt.Color;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Dominant soil (roadmap 2.4): INRAE soil map of France (sols dominants, Référentiel pédologique), read through the WFS
 * of the Géoplateforme. The GeoJSON answer of each tile is kept in {@code cache/soil_raw/}.
 * <p>
 * The 34 soil names are grouped into the {@link Soil} classes that change the blocks under the surface.
 */
public final class SoilService {

    /**
     * Soil classes written in the geology tile. Never reuse an id: the plugin maps them to blocks.
     */
    public enum Soil {
        UNKNOWN(0), DEEP(1), THIN(2), ALLUVIAL(3), PODZOL(4), SAND(5), PEBBLES(6), PEAT(7), CLAY(8), WET(9), COASTAL(10),
        /** Red tropical soils, overseas only ({@link OverseasGeology#soil}). */
        FERRALLITIC(11);

        private final int id;

        Soil(int id) {
            this.id = id;
        }

        public int id() {
            return this.id;
        }
    }

    private static final String ROOT_URL = "https://data.geopf.fr/wfs/ows?SERVICE=WFS&VERSION=2.0.0&REQUEST=GetFeature" +
                                           "&TYPENAMES=INRAE_CARTE-SOLS:sols_dominants_france_metropolitaine&OUTPUTFORMAT=application/json" +
                                           "&PROPERTYNAME=nom_sol_dominant,the_geom_l93&COUNT=5000";

    private static final Map<String, Soil> SOILS = new HashMap<>();

    private static final CloseableHttpClient HTTP_CLIENT;

    static {
        for (String name : new String[]{"BRUNISOL", "COLLUVIOSOL", "NEOLUVISOL", "LUVISOL", "ALOCRISOL", "CALCISOL", "CALCOSOL", "FERSIALSOL",
                                        "VERACRISOL", "ANDOSOL", "ANTHROPOSOL", "LUVISOL-REDOXISOL", "BRUNISOL-REDOXISOL",
                                        "NEOLUVISOL-REDOXISOL", "COLLUVIOSOL-REDOXISOL"}) {
            SOILS.put(name, Soil.DEEP);
        }
        for (String name : new String[]{"RENDOSOL", "RENDISOL", "LITHOSOL", "RANKOSOL", "REGOSOL", "DOLOMITOSOL"}) {
            SOILS.put(name, Soil.THIN);
        }
        SOILS.put("FLUVIOSOL", Soil.ALLUVIAL);
        SOILS.put("PODZOSOL", Soil.PODZOL);
        SOILS.put("ARENOSOL", Soil.SAND);
        SOILS.put("PEYROSOL", Soil.PEBBLES);
        SOILS.put("HISTOSOL", Soil.PEAT);
        SOILS.put("ORGANOSOL", Soil.PEAT);
        SOILS.put("PELOSOL", Soil.CLAY);
        SOILS.put("VERTISOL", Soil.CLAY);
        SOILS.put("PLANOSOL", Soil.CLAY);
        SOILS.put("REDOXISOL", Soil.WET);
        SOILS.put("REDUCTISOL", Soil.WET);
        SOILS.put("SODISALISOL", Soil.COASTAL);
        SOILS.put("THALASSOSOL", Soil.COASTAL);

        PoolingHttpClientConnectionManager connectionManager = new PoolingHttpClientConnectionManager();
        connectionManager.setMaxTotal(4);
        connectionManager.setDefaultMaxPerRoute(4);
        HTTP_CLIENT = HttpClientBuilder.create().setConnectionManager(connectionManager).build();
    }


    private static final PerTerritory<SoilService> INSTANCES = new PerTerritory<>(SoilService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static SoilService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private SoilService(Territory territory) {
        this.territory = territory;
    }

    /**
     * Paints each soil polygon crossing the tile with the colour whose RGB is its {@link Soil} id; nothing overseas, which the
     * map leaves out.
     */
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) throws IOException {
        if (!this.territory.hasMetropolitanMaps()) {
            return;
        }

        Path raw = TileCacheUtils.getOrCreate(
                CacheLayer.SOIL_RAW.tile(this.territory, boundingBox, "json"),
                tempFile -> HTTP_CLIENT.execute(new HttpGet(ROOT_URL + "&SRSNAME=" + this.territory.epsg() + "&BBOX=" + (int) boundingBox.getMinLongitude() + "," + (int) boundingBox.getMinLatitude() + "," +
                                                            (int) boundingBox.getMaxLongitude() + "," + (int) boundingBox.getMaxLatitude() +
                                                            "," + this.territory.epsg()), response -> {
                    String type = response.getEntity().getContentType();
                    if (response.getCode() != 200 || type == null || !type.startsWith("application/json")) {
                        throw new IOException("Géoplateforme WFS returned HTTP " + response.getCode() + " " + type);
                    }
                    try (OutputStream outputStream = Files.newOutputStream(tempFile)) {
                        response.getEntity().writeTo(outputStream);
                    }
                    return null;
                }));

        for (Feature feature : FeatureConverter.toFeatureCollection(Files.readString(raw)).getFeatures()) {
            Geometry geometry = feature.getSimpleGeometry();
            Object name = feature.getProperties().get("nom_sol_dominant");
            Soil soil = name == null ? Soil.UNKNOWN : SOILS.getOrDefault(name.toString(), Soil.UNKNOWN);
            if (geometry != null && soil != Soil.UNKNOWN) {
                GeopackageUtils.drawGeometry(boundingBox, graphics, geometry, new Paint(new Color(soil.id()), 0));
            }
        }
    }
}
