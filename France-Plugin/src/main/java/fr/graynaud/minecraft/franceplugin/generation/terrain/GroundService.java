package fr.graynaud.minecraft.franceplugin.generation.terrain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class GroundService extends CachedGenerationService<Color[][], Color> {

    public static final Color GRAVEL_COLOR = Color.GRAY;

    public static final Color ROCHER_COLOR = Color.DARK_GRAY;

    public static final Color SAND_COLOR = Color.YELLOW;

    public static final Color PINE_TREE_COLOR = new Color(0, 100, 0);

    public static final Color MIXED_FOREST_COLOR = new Color(0, 120, 0);

    public static final Color OPEN_FOREST_COLOR = new Color(0, 80, 0);

    /**
     * Mangrove, overseas: trees rooted in mud. Must match {@code VegetationGeoPackageService.MANGROVE_COLOR} on the server.
     */
    public static final Color MANGROVE_COLOR = new Color(0, 60, 0);

    /**
     * Glacier or permanent snowfield, as written by the server's {@code WaterGeoPackageService.GLACIER_COLOR}.
     */
    public static final Color GLACIER_COLOR = Color.WHITE;

    /**
     * A spring of the BD TOPO (roadmap 3.4), one pixel: a water source block that flows down the slope. Must match
     * {@code SourceGeoPackageService.SOURCE_COLOR} on the server.
     */
    public static final Color SOURCE_COLOR = new Color(0, 255, 255);

    public static final Color BUSH_COLOR = new Color(0, 200, 0);

    /**
     * Green channel of a marsh pixel (R = 0, B = depth + 1), as written by the server's WaterGeoPackageService.
     */
    public static final int MARSH_GREEN = 1;

    /**
     * Green channel of a sea pixel (roadmap 5.1): the water surface is at 0 m. Must match the server's
     * {@code SeaService.SEA_GREEN}.
     */
    public static final int SEA_GREEN = 2;

    /**
     * The ocean between the territories: 60 blocks deep, the deepest sea of the tiles ({@code SeaService.MAX_BLOCKS} on the
     * server).
     */
    private static final Color OCEAN_COLOR = new Color(0, SEA_GREEN, 61);

    /**
     * Open water, marsh or sea: R = 0, B = depth + 1, G = 0 (water), {@link #MARSH_GREEN} (marsh) or {@link #SEA_GREEN}
     * (sea).
     */
    public static boolean isWater(Color ground) {
        return ground.getRed() == 0 && ground.getBlue() > 0 && ground.getGreen() <= SEA_GREEN;
    }

    public static boolean isSea(Color ground) {
        return ground.getRed() == 0 && ground.getBlue() > 0 && ground.getGreen() == SEA_GREEN;
    }

    public static boolean isMarsh(Color ground) {
        return ground.getRed() == 0 && ground.getBlue() > 0 && ground.getGreen() == MARSH_GREEN;
    }

    /**
     * @return depth in blocks of a water or marsh pixel, at least 1: the elevation is the water surface, the bed is dug that deep below it
     */
    public static int waterDepth(Color ground) {
        return Math.max(ground.getBlue() - 1, 1);
    }

    private static final Map<Integer, Color> COLOR_MAP = new ConcurrentHashMap<>();

    public static GroundService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final GroundService INSTANCE = new GroundService();
    }

    private GroundService() {
        super("ground", Color.BLACK, OCEAN_COLOR, GroundService::getGround);
    }

    private static Color getGround(Color[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return Color.BLACK;
        }

        return data[maxZ - pos.getValue()][pos.getKey() - minX];
    }

    @Override
    protected Color[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage image = ImageIO.read(inputStream);
            Color[][] data = new Color[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    int color = image.getRGB(x, y);

                    COLOR_MAP.putIfAbsent(color, new Color(color));
                    data[IMAGE_SIZE - y - 1][x] = COLOR_MAP.get(color);
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
