package fr.graynaud.minecraft.francepluginserver.generation.geology;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.GeopackageUtils;
import fr.graynaud.minecraft.francepluginserver.generation.Paint;
import fr.graynaud.minecraft.francepluginserver.projection.Utm;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;
import mil.nga.sf.Geometry;
import mil.nga.sf.Point;
import mil.nga.sf.Polygon;
import mil.nga.sf.geojson.Feature;
import mil.nga.sf.geojson.FeatureConverter;

import java.awt.Color;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Rock type under the surface (roadmap 2.1): simplified lithology of France at 1:1,000,000 from the BRGM, in
 * {@code $DATA_PATH/geology.json} (written by {@code tools/fetch_geology.py}). About 1,400 polygons, kept in memory.
 * <p>
 * Codes ({@code CODE_GEOL}): 1 clays, 2 limestones, marls and gypsum, 3 chalk, 5 sandstones, 6 sands, 7 basalts and
 * rhyolites, 8 granites, 9 ophiolites, 10 gneiss, 11 micaschists, 12 schists and sandstones. 0 where the map says nothing.
 * Overseas, a table written by hand takes its place ({@link OverseasGeology}), with two more codes: 13 andesites, 14 recent lava.
 */
public final class LithologyService {

    private static final Logger LOGGER = LoggerFactory.getLogger(LithologyService.class);

    private final List<Unit> units = new ArrayList<>();

    private record Unit(int code, Geometry geometry, double minX, double minY, double maxX, double maxY) {
    }

    private static final PerTerritory<LithologyService> INSTANCES = new PerTerritory<>(LithologyService::new);

    /**
     * The service of a territory, created on first use.
     */
    public static LithologyService of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private LithologyService(Territory territory) {
        Path file = DataPaths.getDataPath(territory).resolve("geology.json");
        if (!territory.hasMetropolitanMaps()) {
            for (OverseasGeology.Area area : OverseasGeology.areas(territory)) {
                add(area.code(), area.polygon((Utm) territory.projection()));
            }
            return;
        }

        String json;
        try {
            json = Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing " + file + ": run tools/fetch_geology.py <data folder>", e);
        }

        for (Feature feature : FeatureConverter.toFeatureCollection(json).getFeatures()) {
            Geometry geometry = feature.getSimpleGeometry();
            if (!(geometry instanceof Polygon polygon) || !(feature.getProperties().get("code") instanceof Number code)) {
                continue;
            }
            add(code.intValue(), polygon);
        }

        if (this.units.isEmpty()) {
            throw new IllegalStateException(file + " holds no polygon: rerun tools/fetch_geology.py");
        }
    }

    private void add(int code, Polygon polygon) {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        for (Point point : polygon.getExteriorRing().getPoints()) {
            minX = Math.min(minX, point.getX());
            minY = Math.min(minY, point.getY());
            maxX = Math.max(maxX, point.getX());
            maxY = Math.max(maxY, point.getY());
        }
        this.units.add(new Unit(code, polygon, minX, minY, maxX, maxY));
    }

    /**
     * Paints each lithology polygon crossing the tile with the colour whose RGB is its code.
     */
    public void paint(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        for (Unit unit : this.units) {
            if (unit.maxX() >= boundingBox.getMinLongitude() && unit.minX() <= boundingBox.getMaxLongitude() &&
                unit.maxY() >= boundingBox.getMinLatitude() && unit.minY() <= boundingBox.getMaxLatitude()) {
                GeopackageUtils.drawGeometry(boundingBox, graphics, unit.geometry(), new Paint(new Color(unit.code()), 0));
            }
        }
    }
}
