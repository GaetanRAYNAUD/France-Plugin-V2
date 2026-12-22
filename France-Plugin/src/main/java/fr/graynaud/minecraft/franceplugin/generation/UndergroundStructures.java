package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.server.MinecraftServer;
import org.bukkit.block.Biome;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Roadmap 11.6: the vanilla structures that hold what nothing else gives (mace, heavy core, trial keys, sculk, echo
 * shards, armor trims, discs, heart of the sea), buried deep enough to be invisible from the surface:
 * <ul>
 *     <li>trial chambers and ancient cities near the bottom of the world, under the land only (the sea bed can be close
 *     to it), with their vanilla jigsaw pieces, much rarer than in vanilla since every land biome now gets them;</li>
 *     <li>buried treasures under the beaches, as in vanilla.</li>
 * </ul>
 * And, on the sea bed (roadmap 11.10), the shipwrecks and the ocean ruins, rarer than in vanilla: the game lays them on
 * the bed it finds, whatever its height, and {@link StructurePlacer} leaves out those that would stand out of the water.
 * <p>
 * Every other overworld structure (villages, temples, mineshafts, strongholds…) stays out: they are man-made and stand
 * at the surface, or give nothing that this world lacks (what only they gave is sold by the trader,
 * {@link TraderOffers}). The ocean monuments are placed by {@link OceanMonuments}: vanilla builds them from its own sea
 * level. The datapack does all of it, through the vanilla files: the {@code has_structure} biome tags, the
 * start height of the structures and the spacing of their sets.
 */
public final class UndergroundStructures {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /**
     * The overworld {@code has_structure} tags: all of them are replaced, empty but for the structures kept.
     */
    private static final List<String> OVERWORLD_TAGS = List.of(
            "abandoned_camp_bamboo_jungle", "abandoned_camp_birch_forest", "abandoned_camp_cherry_grove", "abandoned_camp_dappled_forest",
            "abandoned_camp_flower_forest", "abandoned_camp_forest", "abandoned_camp_meadow", "abandoned_camp_old_growth_birch_forest",
            "abandoned_camp_old_growth_pine_taiga", "abandoned_camp_old_growth_spruce_taiga", "abandoned_camp_pale_garden",
            "abandoned_camp_savanna", "abandoned_camp_snowy_taiga", "abandoned_camp_sparse_jungle", "abandoned_camp_swamp",
            "abandoned_camp_taiga", "abandoned_camp_windswept_forest", "abandoned_camp_wooded_badlands", "ancient_city",
            "buried_treasure", "desert_pyramid", "igloo", "jungle_temple", "mineshaft", "mineshaft_mesa", "ocean_monument",
            "ocean_ruin_cold", "ocean_ruin_warm", "pillager_outpost", "ruined_portal_desert", "ruined_portal_jungle",
            "ruined_portal_mountain", "ruined_portal_ocean", "ruined_portal_standard", "ruined_portal_swamp", "shipwreck",
            "shipwreck_beached", "stronghold", "swamp_hut", "trail_ruins", "trial_chambers", "village_desert", "village_plains",
            "village_savanna", "village_snowy", "village_taiga", "woodland_mansion");

    /**
     * Blocks above the bottom of the world of the lowest and highest start of the trial chambers (vanilla: -40 to -20,
     * 24 to 44 blocks above the bottom of a vanilla world), and of the ancient cities (vanilla: -27, 37 above it): the
     * pieces below the start need that room, those that would go under the bottom are left out. The tops stay under
     * the sea level, so under the land.
     */
    private static final int TRIAL_MIN = 24;

    private static final int TRIAL_MAX = 30;

    private static final int CITY = 32;

    /**
     * Spacing and separation of the sets, in chunks (vanilla: 34/12 for the trial chambers, 24/8 for the ancient
     * cities, which only come in the rare deep dark).
     */
    private static final int TRIAL_SPACING = 64;

    private static final int TRIAL_SEPARATION = 24;

    private static final int CITY_SPACING = 128;

    private static final int CITY_SEPARATION = 48;

    /**
     * Vanilla: 24/4 for the shipwrecks and 20/8 for the ocean ruins, so one every 384 and 320 blocks.
     */
    private static final int WRECK_SPACING = 64;

    private static final int WRECK_SEPARATION = 24;

    private static final int RUIN_SPACING = 96;

    private static final int RUIN_SEPARATION = 32;

    private static final List<String> COLD_SEAS = List.of("minecraft:ocean", "minecraft:deep_ocean", "minecraft:cold_ocean", "minecraft:deep_cold_ocean");

    private static final List<String> WARM_SEAS = List.of("minecraft:lukewarm_ocean", "minecraft:deep_lukewarm_ocean", "minecraft:warm_ocean");

    private static final List<String> SEAS = Stream.concat(COLD_SEAS.stream(), WARM_SEAS.stream()).toList();

    /**
     * The structures and sets rewritten by {@link #write}, under {@code data/minecraft/worldgen}.
     */
    private static final List<String> WORLDGEN_FILES = List.of("structure/trial_chambers.json", "structure/ancient_city.json",
                                                               "structure_set/trial_chambers.json", "structure_set/ancient_cities.json",
                                                               "structure_set/shipwrecks.json", "structure_set/ocean_ruins.json");

    /**
     * The structures a fed dolphin leads to (vanilla: wrecks and ruins). Emptied: the game looks for them on the main
     * thread, up to 50 cells of a set away, and each cell may need a tile that takes seconds to make.
     */
    private static final String DOLPHINS = "tags/worldgen/structure/dolphin_located.json";

    private UndergroundStructures() {
    }

    /**
     * Writes the files into the datapack, or removes them when {@code enabled} is false.
     *
     * @param sea whether the shipwrecks and the ocean ruins are there too
     * @return whether a file changed: the datapack is read only at startup
     */
    public static boolean write(Path datapack, boolean enabled, boolean sea) throws IOException {
        Path minecraft = datapack.resolve("data").resolve("minecraft");
        Map<Path, JsonObject> files = new LinkedHashMap<>();

        if (enabled) {
            List<Biome> land = new ArrayList<>(BiomeVariants.bases());
            land.remove(Biome.BEACH);
            List<String> deep = BiomeVariants.variantIds(land);
            List<String> beaches = BiomeVariants.variantIds(List.of(Biome.BEACH));

            Path tags = minecraft.resolve("tags").resolve("worldgen").resolve("biome").resolve("has_structure");
            for (String tag : OVERWORLD_TAGS) {
                List<String> biomes = switch (tag) {
                    case "trial_chambers", "ancient_city" -> deep;
                    case "buried_treasure" -> beaches;
                    case "shipwreck" -> sea ? SEAS : List.of();
                    case "ocean_ruin_cold" -> sea ? COLD_SEAS : List.of();
                    case "ocean_ruin_warm" -> sea ? WARM_SEAS : List.of();
                    default -> List.of();
                };
                files.put(tags.resolve(tag + ".json"), tag(biomes));
            }
            files.put(minecraft.resolve(DOLPHINS), tag(List.of()));

            Path structures = minecraft.resolve("worldgen").resolve("structure");
            JsonObject chambers = readVanilla("worldgen/structure/trial_chambers.json");
            JsonObject height = new JsonObject();
            height.addProperty("type", "minecraft:uniform");
            int bottom = worldBottom();
            height.add("min_inclusive", absolute(bottom + TRIAL_MIN));
            height.add("max_inclusive", absolute(bottom + TRIAL_MAX));
            chambers.add("start_height", height);
            files.put(structures.resolve("trial_chambers.json"), chambers);

            JsonObject city = readVanilla("worldgen/structure/ancient_city.json");
            city.add("start_height", absolute(bottom + CITY));
            files.put(structures.resolve("ancient_city.json"), city);

            Path sets = minecraft.resolve("worldgen").resolve("structure_set");
            files.put(sets.resolve("trial_chambers.json"), spaced("worldgen/structure_set/trial_chambers.json", TRIAL_SPACING, TRIAL_SEPARATION));
            files.put(sets.resolve("ancient_cities.json"), spaced("worldgen/structure_set/ancient_cities.json", CITY_SPACING, CITY_SEPARATION));
            files.put(sets.resolve("shipwrecks.json"), spaced("worldgen/structure_set/shipwrecks.json", WRECK_SPACING, WRECK_SEPARATION));
            files.put(sets.resolve("ocean_ruins.json"), spaced("worldgen/structure_set/ocean_ruins.json", RUIN_SPACING, RUIN_SEPARATION));
        }

        boolean changed = false;
        for (Map.Entry<Path, JsonObject> file : files.entrySet()) {
            byte[] content = GSON.toJson(file.getValue()).getBytes(StandardCharsets.UTF_8);
            Files.createDirectories(file.getKey().getParent());
            if (!Files.exists(file.getKey()) || !Arrays.equals(content, Files.readAllBytes(file.getKey()))) {
                Files.write(file.getKey(), content);
                changed = true;
            }
        }
        if (!enabled) {
            for (String tag : OVERWORLD_TAGS) {
                changed |= Files.deleteIfExists(minecraft.resolve("tags").resolve("worldgen").resolve("biome").resolve("has_structure").resolve(tag + ".json"));
            }
            changed |= Files.deleteIfExists(minecraft.resolve(DOLPHINS));
            for (String file : WORLDGEN_FILES) {
                changed |= Files.deleteIfExists(minecraft.resolve("worldgen").resolve(file));
            }
        }
        return changed;
    }

    /**
     * An absolute height: {@code above_bottom} would count from the bottom of the vanilla noise settings (Y -64), which
     * the structures read through the generator, not from the bottom of this world.
     */
    private static JsonObject absolute(int y) {
        JsonObject anchor = new JsonObject();
        anchor.addProperty("absolute", y);
        return anchor;
    }

    /**
     * Bottom of the world, from the dimension type of the plugin's datapack.
     */
    private static int worldBottom() throws IOException {
        try (InputStream in = UndergroundStructures.class.getClassLoader().getResourceAsStream("datapack/overworld.json")) {
            if (in == null) {
                throw new IOException("datapack/overworld.json not found in the plugin");
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().get("min_y").getAsInt();
        }
    }

    /**
     * A tag that replaces the vanilla one.
     */
    private static JsonObject tag(List<String> ids) {
        JsonObject json = new JsonObject();
        json.addProperty("replace", true);
        JsonArray values = new JsonArray();
        ids.forEach(values::add);
        json.add("values", values);
        return json;
    }

    private static JsonObject spaced(String resource, int spacing, int separation) throws IOException {
        JsonObject set = readVanilla(resource);
        JsonObject placement = set.getAsJsonObject("placement");
        placement.addProperty("spacing", spacing);
        placement.addProperty("separation", separation);
        return set;
    }

    private static JsonObject readVanilla(String path) throws IOException {
        String resource = "data/minecraft/" + path;
        try (InputStream in = MinecraftServer.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Vanilla file not found in the server jar: " + resource);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
