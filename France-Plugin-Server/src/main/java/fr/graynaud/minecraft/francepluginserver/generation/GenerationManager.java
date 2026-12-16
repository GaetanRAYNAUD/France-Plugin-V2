package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.DataPaths;
import fr.graynaud.minecraft.francepluginserver.generation.climate.ClimateService;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.CorineLandCoverService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.BeachGeoPackageService;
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

    private static final WaterGeoPackageService WATER_SERVICE = WaterGeoPackageService.getInstance();

    private static final VegetationGeoPackageService VEGETATION_SERVICE = VegetationGeoPackageService.getInstance();

    private static final StreamGeoPackageService STREAM_SERVICE = StreamGeoPackageService.getInstance();

    private static final BeachGeoPackageService BEACH_SERVICE = BeachGeoPackageService.getInstance();

    private final Path groundCache;

    private final Path biomeCache;

    private final Path geologyCache;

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
        this.groundCache = DataPaths.getCachePath().resolve("ground");
        this.biomeCache = DataPaths.getCachePath().resolve("biome");
        this.geologyCache = DataPaths.getCachePath().resolve("geology");
    }

    public Path ground(BoundingBox boundingBox) {
        return generate(boundingBox, this::ground, this.groundCache);
    }

    /**
     * Biome tile, computed from the ground and elevation tiles (generated first if needed), CORINE Land Cover and the climate: see {@link BiomeLayer}.
     */
    public Path biome(BoundingBox boundingBox) {
        Path cacheFile = this.biomeCache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> {
            Path ground = ground(boundingBox);
            Path elevation = IgnElevationService.getInstance().paint(boundingBox);
            BiomeLayer.paint(ground, elevation, CorineLandCoverService.getInstance().codes(boundingBox),
                             ClimateService.getInstance().seaLevelTemperature(boundingBox), tempFile);
        });
    }

    /**
     * Geology tile: rock type and soil class of each pixel, see {@link GeologyLayer}.
     */
    public Path geology(BoundingBox boundingBox) {
        Path cacheFile = this.geologyCache.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> GeologyLayer.paint(boundingBox, tempFile));
    }

    private void ground(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        VEGETATION_SERVICE.paint(boundingBox, graphics);
        STREAM_SERVICE.paint(boundingBox, graphics); //Before water: rivers keep their computed depth
        WATER_SERVICE.paint(boundingBox, graphics);
        BEACH_SERVICE.paint(boundingBox, graphics);
    }

    private Path generate(BoundingBox boundingBox, BiConsumer<BoundingBox, FeatureTileGraphics> biConsumer, Path cachePath) {
        Path cacheFile = cachePath.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");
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
