package fr.graynaud.minecraft.francepluginserver.generation;

import fr.graynaud.minecraft.francepluginserver.Territory;
import fr.graynaud.minecraft.francepluginserver.generation.climate.ClimateService;
import fr.graynaud.minecraft.francepluginserver.generation.geology.Charm50Service;
import fr.graynaud.minecraft.francepluginserver.generation.geology.DepositService;
import fr.graynaud.minecraft.francepluginserver.generation.geology.LithologyService;
import fr.graynaud.minecraft.francepluginserver.generation.geology.OverseasGeology;
import fr.graynaud.minecraft.francepluginserver.generation.geology.SoilService;
import mil.nga.geopackage.BoundingBox;
import mil.nga.geopackage.tiles.features.FeatureTileGraphics;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Geology of each pixel (roadmap 2.1 and 2.4): red = lithology code ({@link LithologyService}, refined by {@link Charm50Service}), green = soil class
 * ({@link SoilService.Soil}), blue = ore of a real deposit ({@link DepositService}, roadmap 4.2). Must match the plugin's {@code GeologyService}: see the encoding contract in
 * docs/architecture.md.
 */
public final class GeologyLayer {

    private GeologyLayer() {
    }

    public static void paint(Territory territory, BoundingBox boundingBox, Path target) throws IOException {
        int width = (int) (boundingBox.getMaxLongitude() - boundingBox.getMinLongitude());
        int height = (int) (boundingBox.getMaxLatitude() - boundingBox.getMinLatitude());

        int[] rock = draw(width, height, graphics -> {
            // The 1:50,000 maps over the 1:1,000,000 one, which shows where they have nothing
            LithologyService.of(territory).paint(boundingBox, graphics);
            Charm50Service.of(territory).paint(boundingBox, graphics);
        });
        int[] soil = draw(width, height, graphics -> SoilService.of(territory).paint(boundingBox, graphics));
        if (!territory.hasMetropolitanMaps()) {
            float[][] rain = ClimateService.of(territory).precipitation(boundingBox);
            for (int i = 0; i < soil.length; i++) {
                soil[i] = OverseasGeology.soil(territory, rock[i], rain[i / width][i % width]).id();
            }
        }
        int[] ores = DepositService.of(territory).ores(boundingBox, width, height);

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < rock.length; i++) {
            image.setRGB(i % width, i / width, (rock[i] & 0xFF) << 16 | (soil[i] & 0xFF) << 8 | ores[i]);
        }

        ImageIO.write(image, "png", target.toFile());
    }

    private interface Painter {
        void paint(FeatureTileGraphics graphics) throws IOException;
    }

    /**
     * Pixels drawn by {@code painter}, 0 where nothing was drawn.
     */
    private static int[] draw(int width, int height, Painter painter) throws IOException {
        FeatureTileGraphics graphics = new FeatureTileGraphics(width, height);
        painter.paint(graphics);
        BufferedImage image = Optional.ofNullable(graphics.createImage()).orElseGet(() -> new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
        graphics.dispose();

        int[] pixels = image.getRGB(0, 0, width, height, null, 0, width);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (pixels[i] >>> 24) == 0 ? 0 : pixels[i] & 0xFFFFFF;
        }
        return pixels;
    }
}
