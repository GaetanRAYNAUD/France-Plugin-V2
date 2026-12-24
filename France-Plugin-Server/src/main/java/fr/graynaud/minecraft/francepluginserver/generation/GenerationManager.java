package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.PerTerritory;
import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.climate.ClimateService;
import fr.graynaud.minecraft.francepluginserver.generation.elevation.IgnElevationService;
import fr.graynaud.minecraft.francepluginserver.generation.sea.SeaService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.CanopyService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.ForestService;
import fr.graynaud.minecraft.francepluginserver.generation.landcover.FormationService;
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

    private static final PerTerritory<GenerationManager> INSTANCES = new PerTerritory<>(GenerationManager::new);

    /**
     * The service of a territory, created on first use.
     */
    public static GenerationManager of(Territory territory) {
        return INSTANCES.get(territory);
    }

    private final Territory territory;

    private final WaterGeoPackageService water;

    private final VegetationGeoPackageService vegetation;

    private final StreamGeoPackageService streams;

    private final BeachGeoPackageService beaches;

    private final SourceGeoPackageService sources;

    private GenerationManager(Territory territory) {
        this.territory = territory;
        this.water = WaterGeoPackageService.of(territory);
        this.vegetation = VegetationGeoPackageService.of(territory);
        this.streams = StreamGeoPackageService.of(territory);
        this.beaches = BeachGeoPackageService.of(territory);
        this.sources = SourceGeoPackageService.of(territory);
    }

    public Path ground(BoundingBox boundingBox) {
        return generate(boundingBox, this::ground, CacheLayer.GROUND);
    }

    /**
     * Biome tile, computed from the ground and elevation tiles (generated first if needed), CORINE Land Cover and the climate: see {@link BiomeLayer}.
     *
     * @throws IncompleteTileException when the canopy heights could not be downloaded: the tile, with trees of the default
     *                                 sizes, is not kept. An error instead would have the plugin fill the chunks with plains.
     */
    public Path biome(BoundingBox boundingBox) {
        Path cacheFile = CacheLayer.BIOME.tile(this.territory, boundingBox, "png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> {
            Path ground = ground(boundingBox);
            Path elevation = IgnElevationService.of(this.territory).paint(boundingBox);
            boolean mediterranean = this.territory == Territory.FXX && boundingBox.getMinLongitude() >= MEDITERRANEAN_MIN_X
                                    && boundingBox.getMaxLatitude() <= MEDITERRANEAN_MAX_Y;
            float[][] canopy;
            Exception canopyFailure = null;
            try {
                canopy = CanopyService.of(this.territory).heights(boundingBox);
            } catch (IOException | RuntimeException e) {
                canopy = CanopyService.noData(boundingBox);
                canopyFailure = e;
            }
            BiomeLayer.paint(this.territory, boundingBox, ground, elevation, CorineLandCoverService.of(this.territory).codes(boundingBox),
                             ClimateService.of(this.territory).seaLevelTemperature(boundingBox), mediterranean,
                             canopy,
                             ClimateService.of(this.territory).precipitation(boundingBox),
                             ForestService.of(this.territory).essences(boundingBox),
                             FormationService.of(this.territory).formations(boundingBox), tempFile);
            if (canopyFailure != null) {
                throw new IncompleteTileException("Canopy heights unavailable for " + cacheFile.getFileName() + ", tile not kept: " + canopyFailure.getMessage(),
                                                  Files.readAllBytes(tempFile), canopyFailure);
            }
        });
    }

    /**
     * Geology tile: rock type and soil class of each pixel, see {@link GeologyLayer}.
     */
    public Path geology(BoundingBox boundingBox) {
        Path cacheFile = CacheLayer.GEOLOGY.tile(this.territory, boundingBox, "png");
        return TileCacheUtils.getOrCreate(cacheFile, tempFile -> GeologyLayer.paint(this.territory, boundingBox, tempFile));
    }

    private void ground(BoundingBox boundingBox, FeatureTileGraphics graphics) {
        IgnElevationService.of(this.territory).paintAbroad(boundingBox, graphics);
        this.vegetation.paint(boundingBox, graphics);
        this.sources.paint(boundingBox, graphics); //Before streams and water: a spring on them is covered
        this.streams.paint(boundingBox, graphics); //Before water: rivers keep their computed depth
        this.water.paint(boundingBox, graphics);
        SeaService.of(this.territory).paint(boundingBox, graphics); //After inland water, before the foreshore (roadmap 5.1)
        this.beaches.paint(boundingBox, graphics);
    }

    private Path generate(BoundingBox boundingBox, BiConsumer<BoundingBox, FeatureTileGraphics> biConsumer, CacheLayer layer) {
        Path cacheFile = layer.tile(this.territory, boundingBox, "png");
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
