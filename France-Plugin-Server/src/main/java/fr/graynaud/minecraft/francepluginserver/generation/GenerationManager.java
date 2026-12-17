package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.generation.climate.ClimateService;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.CanopyService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.ForestService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.CorineLandCoverService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.BeachGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.SourceGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.StreamGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.VegetationGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.WaterGeoPackageService;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;

import javax.imageio.ImageIO;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.function.BiConsumer;

public class GenerationManager {

    /**
     * Lambert 93 limits of the Mediterranean: a tile east of X and south of Y is on the Mediterranean, the Atlantic coast
     * of the Basque Country (X 330 000) and Corsica (X > 1 100 000, Mediterranean) fall on the right side.
     */
    private static final double MEDITERRANEAN_MIN_X = 600_000;

    private static final double MEDITERRANEAN_MAX_Y = 6_300_000;

    private static final WaterGeoPackageService WATER_SERVICE = WaterGeoPackageService.getInstance();

    private static final VegetationGeoPackageService VEGETATION_SERVICE = VegetationGeoPackageService.getInstance();

    private static final StreamGeoPackageService STREAM_SERVICE = StreamGeoPackageService.getInstance();

    private static final BeachGeoPackageService BEACH_SERVICE = BeachGeoPackageService.getInstance();

    private static final SourceGeoPackageService SOURCE_SERVICE = SourceGeoPackageService.getInstance();

    public static GenerationManager getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final GenerationManager INSTANCE = new GenerationManager();
    }

    private GenerationManager() {
    }

    public Path ground(BoundingBox boundingBox) {
        return generate(boundingBox, this::ground, CacheLayer.GROUND);
    }

    /**
     * Biome tile, computed from the ground and elevation tiles (generated first if needed), CORINE Land Cover and the climate: see {@link BiomeLayer}.
     */
    public Path biome(BoundingBox boundingBox) {
        Path cacheFile = CacheLayer.BIOME.tile(boundingBox, "png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> {
            Path ground = ground(boundingBox);
            Path elevation = IgnElevationService.getInstance().paint(boundingBox);
            boolean mediterranean = boundingBox.getMinLongitude() >= MEDITERRANEAN_MIN_X && boundingBox.getMaxLatitude() <= MEDITERRANEAN_MAX_Y;
            BiomeLayer.paint(ground, elevation, CorineLandCoverService.getInstance().codes(boundingBox),
                             ClimateService.getInstance().seaLevelTemperature(boundingBox), mediterranean,
                             CanopyService.getInstance().heights(boundingBox),
                             ClimateService.getInstance().precipitation(boundingBox),
                             ForestService.getInstance().essences(boundingBox), tempFile);
        });
    }

    /**
     * Geology tile: rock type and soil class of each pixel, see {@link GeologyLayer}.
     */
    public Path geology(BoundingBox boundingBox) {
        Path cacheFile = CacheLayer.GEOLOGY.tile(boundingBox, "png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> GeologyLayer.paint(boundingBox, tempFile));
    }

    private void ground(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        VEGETATION_SERVICE.paint(boundingBox, graphics);
        SOURCE_SERVICE.paint(boundingBox, graphics); //Before streams and water: a spring on them is covered
        STREAM_SERVICE.paint(boundingBox, graphics); //Before water: rivers keep their computed depth
        WATER_SERVICE.paint(boundingBox, graphics);
        SeaService.getInstance().paint(boundingBox, graphics); //After inland water, before the foreshore (roadmap 5.1)
        BEACH_SERVICE.paint(boundingBox, graphics);
    }

    private Path generate(BoundingBox boundingBox, BiConsumer<BoundingBox, FeatureTileGraphics> biConsumer, CacheLayer layer) {
        Path cacheFile = layer.tile(boundingBox, "png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> {
            FeatureTileGraphics graphics = new FeatureTileGraphics((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                   (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()));

            biConsumer.accept(boundingBox, graphics);

            BufferedImage image = Optional.ofNullable(graphics.createImage())
                                          .orElseGet(() -> new BufferedImage((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                             (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()),
                                                                             BufferedImage.TYPE_INT_ARGB));

            graphics.dispose();
            ImageIO.write(image, "png", tempFile.toFile());
        });
    }
}
