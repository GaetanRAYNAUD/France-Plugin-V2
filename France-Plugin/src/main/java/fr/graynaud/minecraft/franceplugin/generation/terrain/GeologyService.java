package fr.graynaud.minecraft.franceplugin.generation.terrain;

import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.bukkit.Material;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.List;

/**
 * Geology layer (roadmap 2.1 to 2.4): red = lithology code of the BRGM 1:1,000,000 map, green = soil class, both written
 * by the server's {@code GeologyLayer}. The codes and their order in {@link #ROCKS}, {@link #ROCK_NAMES} and {@link Soil}
 * are part of the encoding contract (docs/architecture.md).
 * <p>
 * Blue = ore of a real deposit (roadmap 4.2): 0 none, 1 coal, 2 iron, 3 copper, 4 gold.
 * <p>
 * {@link #getData} returns {@code ore << 16 | rock << 8 | soil}.
 */
public class GeologyService extends CachedGenerationService<int[][], Integer> {

    /**
     * Block of each lithology code, the index being the code.
     */
    public static final List<Material> ROCKS = List.of(Material.STONE, // 0 no data
                                                       Material.TERRACOTTA, // 1 clays
                                                       Material.STONE, // 2 limestones, marls, gypsum
                                                       Material.CALCITE, // 3 chalk
                                                       Material.STONE, // 4 unused
                                                       Material.SANDSTONE, // 5 sandstones
                                                       Material.SANDSTONE, // 6 sands
                                                       Material.BASALT, // 7 basalts and rhyolites
                                                       Material.GRANITE, // 8 granites
                                                       Material.TUFF, // 9 ophiolites
                                                       Material.DIORITE, // 10 gneiss
                                                       Material.ANDESITE, // 11 micaschists
                                                       Material.DEEPSLATE, // 12 schists and sandstones
                                                       Material.ANDESITE, // 13 andesites (overseas)
                                                       Material.BASALT); // 14 recent lava (Piton de la Fournaise)

    /**
     * Code of the bare lava flows of an active volcano.
     */
    public static final int RECENT_LAVA = 14;

    public static final List<String> ROCK_NAMES = List.of("Inconnue", "Argiles", "Calcaires, marnes et gypse", "Craie", "?", "Grès", "Sables",
                                                          "Basaltes et rhyolites", "Granites", "Ophiolites", "Gneiss", "Micaschistes",
                                                          "Schistes et grès", "Andésites", "Laves récentes");

    /**
     * Soil classes, the ordinal being the id written by the server ({@code SoilService.Soil}), with the blocks laid under
     * the surface block, from the top down.
     */
    public enum Soil {
        UNKNOWN("Inconnu", Material.DIRT, Material.DIRT, Material.DIRT),
        DEEP("Sol profond (brunisol, luvisol…)", Material.DIRT, Material.DIRT, Material.DIRT, Material.DIRT),
        THIN("Sol mince (rendosol, lithosol…)", Material.COARSE_DIRT),
        ALLUVIAL("Alluvions (fluviosol)", Material.DIRT, Material.DIRT, Material.GRAVEL, Material.GRAVEL),
        PODZOL("Podzosol", Material.DIRT, Material.COARSE_DIRT, Material.COARSE_DIRT),
        SAND("Sable (arénosol)", Material.SAND, Material.SAND, Material.SAND, Material.SAND),
        PEBBLES("Cailloutis (peyrosol)", Material.GRAVEL, Material.GRAVEL),
        PEAT("Tourbe (histosol)", Material.MUD, Material.MUD, Material.MUD),
        CLAY("Argileux (pélosol, vertisol)", Material.DIRT, Material.CLAY, Material.CLAY),
        WET("Engorgé (rédoxisol, réductisol)", Material.DIRT, Material.DIRT, Material.MUD),
        COASTAL("Littoral salé (thalassosol)", Material.MUD, Material.MUD),
        FERRALLITIC("Sol rouge tropical (ferralsol)", Material.DIRT, Material.TERRACOTTA, Material.TERRACOTTA, Material.TERRACOTTA);

        private final String label;

        private final Material[] layers;

        Soil(String label, Material... layers) {
            this.label = label;
            this.layers = layers;
        }

        public String label() {
            return this.label;
        }

        public Material[] layers() {
            return this.layers;
        }

        public static Soil of(int id) {
            return id >= 0 && id < values().length ? values()[id] : UNKNOWN;
        }
    }

    public static GeologyService getInstance() {
        return Holder.INSTANCE;
    }

    /**
     * Created on first use, once, even when several threads ask at the same time (chunk generation, HTTP requests).
     */
    private static final class Holder {

        private static final GeologyService INSTANCE = new GeologyService();
    }

    private GeologyService() {
        super("geology", 0, 0, GeologyService::getGeology);
    }

    public static Material rock(int geology) {
        int code = rockCode(geology);
        return code >= 0 && code < ROCKS.size() ? ROCKS.get(code) : Material.STONE;
    }

    /**
     * Whether a rock is volcanic: basalts, andesites, recent lava.
     */
    public static boolean isVolcanic(int code) {
        return code == 7 || code == 13 || code == RECENT_LAVA;
    }

    public static int rockCode(int geology) {
        return geology >> 8 & 0xFF;
    }

    /**
     * Ore code of the real deposit under the pixel, 0 without one.
     */
    public static int deposit(int geology) {
        return geology >> 16 & 0xFF;
    }

    public static String rockName(int geology) {
        int code = rockCode(geology);
        return code >= 0 && code < ROCK_NAMES.size() ? ROCK_NAMES.get(code) : "?";
    }

    public static Soil soil(int geology) {
        return Soil.of(geology & 0xFF);
    }

    private static Integer getGeology(int[][] data, Pair<Integer, Integer> region, Pair<Integer, Integer> pos) {
        int minX = ChunkPos.minFromRegion(region.getKey(), region.getValue()).getMinBlockX();
        int maxZ = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1).getMaxBlockZ();

        if (data.length == 0) {
            return 0;
        }

        return data[maxZ - pos.getValue()][pos.getKey() - minX];
    }

    @Override
    protected int[][] handleResponse(ClassicHttpResponse response) {
        try (InputStream inputStream = response.getEntity().getContent()) {
            BufferedImage image = ImageIO.read(inputStream);
            int[][] data = new int[IMAGE_SIZE][IMAGE_SIZE];

            for (int y = 0; y < IMAGE_SIZE; y++) {
                for (int x = 0; x < IMAGE_SIZE; x++) {
                    int rgb = image.getRGB(x, y);
                    data[IMAGE_SIZE - y - 1][x] = (rgb & 0xFF) << 16 | (rgb >> 16 & 0xFF) << 8 | rgb >> 8 & 0xFF;
                }
            }

            return data;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
