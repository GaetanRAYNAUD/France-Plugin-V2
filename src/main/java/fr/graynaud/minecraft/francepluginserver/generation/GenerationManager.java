package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Main;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.BeachGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.BuildingGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.CemeteryGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.RoadGeoPackageService;
import fr.graynaud.minecraft.francepluginserver.generation.geopackage.TrainGeoPackageService;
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

    private static GenerationManager INSTANCE;

    private static final WaterGeoPackageService WATER_SERVICE = WaterGeoPackageService.getInstance();

    private static final VegetationGeoPackageService VEGETATION_SERVICE = VegetationGeoPackageService.getInstance();

    private static final RoadGeoPackageService ROAD_SERVICE = RoadGeoPackageService.getInstance();

    private static final TrainGeoPackageService TRAIN_SERVICE = TrainGeoPackageService.getInstance();

    private static final BuildingGeoPackageService BUILDING_SERVICE = BuildingGeoPackageService.getInstance();

    private static final BeachGeoPackageService BEACH_SERVICE = BeachGeoPackageService.getInstance();

    private static final CemeteryGeoPackageService CEMETERY_SERVICE = CemeteryGeoPackageService.getInstance();

    private final Path groundCache;

    private final Path roadsCache;

    private final Path trainsCache;

    private final Path buildingsCache;

    public static GenerationManager getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new GenerationManager();
        }

        return INSTANCE;
    }

    private GenerationManager() {
        this.groundCache = Main.getCachePath().resolve("ground");
        this.roadsCache = Main.getCachePath().resolve("roads");
        this.buildingsCache = Main.getCachePath().resolve("buildings");
        this.trainsCache = Main.getCachePath().resolve("trains");
    }

    public Path ground(BoundingBox boundingBox) {
        return generate(boundingBox, this::ground, this.groundCache);
    }

    private void ground(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        VEGETATION_SERVICE.paint(boundingBox, graphics);
        WATER_SERVICE.paint(boundingBox, graphics);
        BEACH_SERVICE.paint(boundingBox, graphics);
        CEMETERY_SERVICE.paint(boundingBox, graphics);
    }

    public Path roads(BoundingBox boundingBox) {
        return generate(boundingBox, this::roads, this.roadsCache);
    }

    private void roads(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        ROAD_SERVICE.paint(boundingBox, graphics);
    }

    public Path trains(BoundingBox boundingBox) {
        return generate(boundingBox, this::trains, this.trainsCache);
    }

    private void trains(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        TRAIN_SERVICE.paint(boundingBox);
    }

    public Path buildings(BoundingBox boundingBox) {
        return generate(boundingBox, this::buildings, this.buildingsCache);
    }

    private void buildings(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        BUILDING_SERVICE.paint(boundingBox, graphics);
    }

    private Path generate(BoundingBox boundingBox, BiConsumer<BoundingBox, FeatureTileGraphics> biConsumer, Path cachePath) {
        Path cacheFile = cachePath.resolve((int) boundingBox.getMinLatitude() + "_" + (int) boundingBox.getMinLongitude() + ".png");
        if (!Files.exists(cacheFile)) {
            FeatureTileGraphics graphics = new FeatureTileGraphics((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                   (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()));

            biConsumer.accept(boundingBox, graphics);

            BufferedImage image = Optional.ofNullable(graphics.createImage())
                                          .orElseGet(() -> new BufferedImage((int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude()),
                                                                             (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude()),
                                                                             BufferedImage.TYPE_INT_ARGB));

            graphics.dispose();

            try {
                ImageIO.write(image, "png", cacheFile.toFile());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }

        return cacheFile;
    }
}
