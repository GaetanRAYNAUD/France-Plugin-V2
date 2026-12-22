package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.VegetationService;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Biome;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Regional variants of the land biomes, written into the plugin's datapack (namespace {@value #NAMESPACE}).
 * <ul>
 * <li>Roadmap 1.8: the grass and the leaves take the colour of the climate. Bright green where it rains a lot
 * (Brittany, Basque Country), yellowish where the summer is dry (Provence, Languedoc), dark in the mountains. The
 * temperate variant keeps the colours of the vanilla biome.</li>
 * <li>Roadmap 9.9: wild animals only. Foxes and rabbits in the woods, fields and dunes, wolves in the mountain woods,
 * goats (ibexes, chamois) on the high slopes, frogs in the marshes and salmon in the rivers. The sea keeps the
 * vanilla oceans (dolphins in the warm Mediterranean).</li>
 * <li>Roadmap 11.3: the farm animals come back as their real wild counterparts, so that feathers, eggs, wool, milk and
 * leather can be had: wild boars (pigs), pheasants (chickens), mouflons (sheep), the horses and bulls of the Camargue,
 * donkeys, sea turtles. No llamas.</li>
 * <li>Roadmap 11.8: overseas, one tropical climate whatever the altitude, of the islands or of French Guiana, with its own
 * colours and animals.</li>
 * </ul>
 * Each variant is the vanilla biome of the running server, read from its jar, with only these values changed: the
 * file follows the format of the Minecraft version.
 */
public final class BiomeVariants {

    public static final String NAMESPACE = "france";

    /**
     * Altitude in metres from which the mountain variant applies.
     */
    private static final float MOUNTAIN = 1000;

    /**
     * Annual precipitation in mm from which the rainy variant applies.
     */
    private static final int RAINY = 1000;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final String SPAWNS = "minecraft:gameplay/natural_mob_spawns";

    /**
     * Land biomes of {@link BiomeService#BIOMES} that get variants. The oceans keep the vanilla ones.
     */
    private static final List<Biome> BASES = List.of(Biome.PLAINS, Biome.RIVER, Biome.SWAMP, Biome.BEACH, Biome.STONY_SHORE, Biome.FOREST,
                                                     Biome.TAIGA, Biome.MEADOW, Biome.GROVE, Biome.STONY_PEAKS, Biome.JAGGED_PEAKS,
                                                     Biome.FROZEN_PEAKS, Biome.WINDSWEPT_HILLS, Biome.FROZEN_RIVER, Biome.JUNGLE,
                                                     Biome.SPARSE_JUNGLE, Biome.BAMBOO_JUNGLE, Biome.MANGROVE_SWAMP, Biome.SAVANNA);

    /**
     * Those only found in the tropical territories, which keep their vanilla colours.
     */
    private static final Set<Biome> TROPICAL_ONLY = Set.of(Biome.JUNGLE, Biome.SPARSE_JUNGLE, Biome.BAMBOO_JUNGLE, Biome.MANGROVE_SWAMP, Biome.SAVANNA);

    /**
     * Those never found there: snow and ice.
     */
    private static final Set<Biome> NEVER_TROPICAL = Set.of(Biome.GROVE, Biome.JAGGED_PEAKS, Biome.FROZEN_PEAKS, Biome.FROZEN_RIVER);

    /**
     * Temperature of the tropical variants of the temperate biomes: high enough for rain, never snow, at the top of the
     * Piton des Neiges (3,071 m).
     */
    private static final float TROPICAL_TEMPERATURE = 1.5f;

    /**
     * Climate of a variant, with its grass and leaf colours ({@code null}: the vanilla colours).
     */
    public enum Climate {
        TEMPERATE("", null, null),
        RAINY("_rainy", "#6fbf44", "#4fa52c"),
        DRY("_dry", "#aeb25e", "#8c9b48"),
        MOUNTAIN("_mountain", "#6a9a50", "#4b7a33"),
        /**
         * Saint-Pierre-et-Miquelon: subarctic heaths, bogs and stunted firs.
         */
        COLD("_cold", "#8a9a5b", "#5f7a4a"),
        /**
         * The tropical islands: Antilles, Réunion, Mayotte.
         */
        TROPICAL("_tropical", "#5fc03a", "#3fa82a"),
        /**
         * French Guiana.
         */
        AMAZON("_amazon", "#59c93c", "#30bb0b");

        private final String suffix;

        private final String grass;

        private final String foliage;

        Climate(String suffix, String grass, String foliage) {
            this.suffix = suffix;
            this.grass = grass;
            this.foliage = foliage;
        }

        /**
         * Climate of a column, from its territory ({@code null} in the ocean between them), its altitude in metres and the
         * packed value of {@link VegetationService}.
         */
        public static Climate of(Territory territory, float altitude, int vegetation) {
            if (territory != null && territory.isTropical()) {
                return territory == Territory.GUF ? AMAZON : TROPICAL;
            }
            if (territory == Territory.SPM) {
                return COLD;
            }
            if (altitude >= BiomeVariants.MOUNTAIN) {
                return MOUNTAIN;
            }
            if (VegetationService.summerDry(vegetation)) {
                return DRY;
            }
            return VegetationService.rain(vegetation) >= BiomeVariants.RAINY ? RAINY : TEMPERATE;
        }

        boolean isTropical() {
            return this == TROPICAL || this == AMAZON;
        }

        /**
         * The climates in which a base biome is found.
         */
        static List<Climate> of(Biome base) {
            return Arrays.stream(values())
                         .filter(climate -> climate.isTropical() ? !NEVER_TROPICAL.contains(base) : !TROPICAL_ONLY.contains(base))
                         .toList();
        }
    }

    /**
     * One spawn entry of a biome: entity, weight, and group size.
     */
    private record Spawn(String type, int weight, int min, int max) {

        JsonObject json() {
            JsonObject object = new JsonObject();
            object.addProperty("type", "minecraft:" + this.type);
            if (this.min == this.max) {
                object.addProperty("count", this.min);
            } else {
                JsonObject count = new JsonObject();
                count.addProperty("type", "minecraft:uniform");
                count.addProperty("min_inclusive", this.min);
                count.addProperty("max_inclusive", this.max);
                object.add("count", count);
            }
            object.addProperty("weight", this.weight);
            return object;
        }
    }

    private static final Spawn RABBIT = new Spawn("rabbit", 10, 2, 3);

    private static final Spawn FOX = new Spawn("fox", 6, 1, 2);

    private static final Spawn WOLF = new Spawn("wolf", 6, 2, 4);

    private static final Spawn GOAT = new Spawn("goat", 5, 1, 3);

    private static final Spawn FROG = new Spawn("frog", 10, 2, 5);

    /**
     * Wild animals (category {@code creature}) of each base biome, in every climate.
     */
    private static final Map<Biome, List<Spawn>> ANIMALS = Map.ofEntries(Map.entry(Biome.PLAINS, List.of(RABBIT, FOX)),
                                                                         Map.entry(Biome.RIVER, List.of(new Spawn("frog", 2, 1, 3))),
                                                                         Map.entry(Biome.FROZEN_RIVER, List.of()),
                                                                         Map.entry(Biome.SWAMP, List.of(FROG)),
                                                                         Map.entry(Biome.BEACH, List.of(new Spawn("rabbit", 3, 1, 2))),
                                                                         Map.entry(Biome.STONY_SHORE, List.of()),
                                                                         Map.entry(Biome.FOREST, List.of(FOX, new Spawn("rabbit", 4, 1, 2))),
                                                                         Map.entry(Biome.TAIGA, List.of(FOX, new Spawn("rabbit", 4, 1, 2))),
                                                                         Map.entry(Biome.MEADOW, List.of(RABBIT, FOX)),
                                                                         Map.entry(Biome.GROVE, List.of(WOLF, FOX, new Spawn("rabbit", 4, 1, 2))),
                                                                         Map.entry(Biome.STONY_PEAKS, List.of(GOAT)),
                                                                         Map.entry(Biome.JAGGED_PEAKS, List.of(GOAT)),
                                                                         Map.entry(Biome.FROZEN_PEAKS, List.of(GOAT)),
                                                                         Map.entry(Biome.WINDSWEPT_HILLS, List.of(new Spawn("rabbit", 6, 1, 2), FOX)));

    /**
     * Animals added in the mountain variant: wolves in the woods (the OFB finds the wolf in the Alps, the Jura, the
     * Vosges, the Pyrenees and the Massif Central, all of them above the mountain altitude in part), goats (chamois)
     * on the meadows and the windswept slopes.
     */
    private static final Map<Biome, List<Spawn>> MOUNTAIN_ANIMALS = Map.of(Biome.FOREST, List.of(WOLF),
                                                                           Biome.TAIGA, List.of(WOLF),
                                                                           Biome.MEADOW, List.of(GOAT),
                                                                           Biome.WINDSWEPT_HILLS, List.of(GOAT));

    /**
     * Roadmap 11.3: the farm animals the players need (feathers, eggs, wool, milk, leather), as their real wild
     * counterparts. Wild boars (pigs) in the woods, pheasants (chickens) in the fields and meadows, everywhere.
     */
    private static final Map<Biome, List<Spawn>> WILD_FARM_ANIMALS = Map.of(Biome.FOREST, List.of(new Spawn("pig", 4, 2, 4)),
                                                                            Biome.TAIGA, List.of(new Spawn("pig", 3, 2, 3)),
                                                                            Biome.PLAINS, List.of(new Spawn("chicken", 5, 1, 3)),
                                                                            Biome.MEADOW, List.of(new Spawn("chicken", 3, 1, 2)));

    /**
     * Mouflons (sheep) on the mountain slopes (Alps, Pyrenees, Massif Central).
     */
    private static final Map<Biome, List<Spawn>> MOUNTAIN_FARM_ANIMALS = Map.of(Biome.MEADOW, List.of(new Spawn("sheep", 4, 2, 4)),
                                                                                Biome.WINDSWEPT_HILLS, List.of(new Spawn("sheep", 4, 2, 4)),
                                                                                Biome.STONY_PEAKS, List.of(new Spawn("sheep", 2, 1, 3)));

    /**
     * The Mediterranean climate: horses and bulls (cows) of the Camargue in its marshes and grasslands (mostly plains in
     * the biome tile), mouflons of Corsica and the Cévennes and donkeys on the heaths and dry hills (plains too), sea
     * turtles on the beaches.
     */
    private static final Map<Biome, List<Spawn>> DRY_ANIMALS = Map.of(Biome.SWAMP, List.of(new Spawn("horse", 6, 2, 5), new Spawn("cow", 6, 2, 5)),
                                                                      Biome.PLAINS, List.of(new Spawn("horse", 2, 2, 4), new Spawn("cow", 2, 2, 4),
                                                                                            new Spawn("sheep", 3, 2, 4), new Spawn("donkey", 2, 1, 2)),
                                                                      Biome.WINDSWEPT_HILLS, List.of(new Spawn("sheep", 4, 2, 4), new Spawn("donkey", 2, 1, 2)),
                                                                      Biome.MEADOW, List.of(new Spawn("donkey", 2, 1, 2)),
                                                                      Biome.BEACH, List.of(new Spawn("turtle", 5, 2, 5)));

    private static final Spawn TURTLE = new Spawn("turtle", 5, 2, 5);

    /**
     * Roadmap 11.8: the animals of the tropical islands, in place of all the others. Few wild ones: parakeets, frogs,
     * sea turtles, and the goats, pigs, chickens and cattle gone wild or grazing on the savannas and the high plains.
     */
    private static final Map<Biome, List<Spawn>> TROPICAL_ANIMALS = Map.ofEntries(
            Map.entry(Biome.JUNGLE, List.of(new Spawn("parrot", 10, 1, 2), new Spawn("chicken", 6, 1, 3), new Spawn("pig", 4, 2, 3))),
            Map.entry(Biome.SPARSE_JUNGLE, List.of(new Spawn("parrot", 6, 1, 2), new Spawn("chicken", 6, 1, 3), new Spawn("goat", 3, 1, 3),
                                                   new Spawn("pig", 3, 2, 3), new Spawn("cow", 2, 2, 3))),
            Map.entry(Biome.BAMBOO_JUNGLE, List.of(new Spawn("parrot", 8, 1, 2), new Spawn("chicken", 3, 1, 2))),
            Map.entry(Biome.MANGROVE_SWAMP, List.of(FROG)),
            Map.entry(Biome.SWAMP, List.of(FROG)),
            Map.entry(Biome.RIVER, List.of(new Spawn("frog", 2, 1, 3))),
            Map.entry(Biome.SAVANNA, List.of(new Spawn("goat", 5, 2, 4), new Spawn("cow", 4, 2, 4), new Spawn("chicken", 4, 1, 3), new Spawn("sheep", 2, 2, 3))),
            Map.entry(Biome.PLAINS, List.of(new Spawn("cow", 5, 2, 4), new Spawn("chicken", 4, 1, 3), new Spawn("goat", 3, 1, 3), new Spawn("sheep", 2, 2, 3))),
            Map.entry(Biome.FOREST, List.of(new Spawn("parrot", 5, 1, 2), new Spawn("chicken", 4, 1, 2), new Spawn("pig", 3, 2, 3))),
            Map.entry(Biome.TAIGA, List.of(new Spawn("chicken", 4, 1, 2), new Spawn("pig", 3, 2, 3))),
            Map.entry(Biome.MEADOW, List.of(new Spawn("cow", 5, 2, 4), new Spawn("goat", 3, 1, 3), new Spawn("sheep", 3, 2, 3))),
            Map.entry(Biome.WINDSWEPT_HILLS, List.of(new Spawn("goat", 3, 1, 2))),
            Map.entry(Biome.BEACH, List.of(TURTLE)));

    /**
     * The animals of French Guiana: macaws, ocelots, peccaries (pigs), armadillos, frogs, leatherback turtles.
     */
    private static final Map<Biome, List<Spawn>> AMAZON_ANIMALS = Map.ofEntries(
            Map.entry(Biome.JUNGLE, List.of(new Spawn("parrot", 14, 1, 3), new Spawn("ocelot", 4, 1, 2), new Spawn("pig", 6, 2, 4),
                                            new Spawn("armadillo", 3, 1, 2), new Spawn("frog", 3, 1, 3))),
            Map.entry(Biome.SPARSE_JUNGLE, List.of(new Spawn("parrot", 10, 1, 3), new Spawn("ocelot", 2, 1, 1), new Spawn("pig", 4, 2, 4),
                                                   new Spawn("armadillo", 4, 1, 2), new Spawn("chicken", 3, 1, 3))),
            Map.entry(Biome.BAMBOO_JUNGLE, List.of(new Spawn("parrot", 10, 1, 2), new Spawn("pig", 4, 2, 4))),
            Map.entry(Biome.MANGROVE_SWAMP, List.of(FROG, new Spawn("parrot", 3, 1, 2))),
            Map.entry(Biome.SWAMP, List.of(FROG, new Spawn("parrot", 3, 1, 2))),
            Map.entry(Biome.RIVER, List.of(new Spawn("frog", 3, 1, 3))),
            Map.entry(Biome.SAVANNA, List.of(new Spawn("cow", 5, 2, 4), new Spawn("armadillo", 5, 1, 2), new Spawn("horse", 1, 2, 3), new Spawn("chicken", 3, 1, 3))),
            Map.entry(Biome.PLAINS, List.of(new Spawn("cow", 5, 2, 4), new Spawn("armadillo", 4, 1, 2), new Spawn("chicken", 3, 1, 3), new Spawn("sheep", 2, 2, 3))),
            Map.entry(Biome.FOREST, List.of(new Spawn("parrot", 10, 1, 2), new Spawn("pig", 4, 2, 4))),
            Map.entry(Biome.BEACH, List.of(new Spawn("turtle", 8, 2, 5))));

    /**
     * Resolved variants, by base biome and climate. Filled on first use, once the datapack is loaded: a missing
     * variant (first start, before the datapack) falls back to the vanilla biome.
     */
    private static volatile Map<Biome, Map<Climate, Biome>> variants;

    private BiomeVariants() {
    }

    /**
     * Writes the variants into the datapack folder.
     *
     * @param wildlife whether the spawns are replaced by the wild animals (roadmap 9.9, {@code wildlife} in the
     *                 configuration); otherwise the vanilla spawns are kept
     * @return true if a file was written or removed
     */
    public static boolean write(Path datapack, boolean wildlife) throws IOException {
        Path folder = datapack.resolve("data").resolve(NAMESPACE).resolve("worldgen").resolve("biome");
        Files.createDirectories(folder);
        List<String> written = new ArrayList<>();
        boolean changed = false;

        for (Biome base : BASES) {
            JsonObject vanilla = readVanilla(base);

            for (Climate climate : Climate.of(base)) {
                JsonObject variant = vanilla.deepCopy();
                if (climate.isTropical()) {
                    // The savannas get real rain, unlike the vanilla one
                    variant.addProperty("has_precipitation", true);
                    if (!TROPICAL_ONLY.contains(base)) {
                        variant.addProperty("temperature", TROPICAL_TEMPERATURE);
                    }
                }
                if (climate.grass != null && !Biome.SWAMP.equals(base) && !TROPICAL_ONLY.contains(base)) {
                    JsonObject effects = variant.getAsJsonObject("effects");
                    effects.addProperty("grass_color", climate.grass);
                    effects.addProperty("foliage_color", climate.foliage);
                }
                if (wildlife) {
                    setAnimals(variant, base, climate);
                }

                String name = name(base, climate) + ".json";
                written.add(name);
                byte[] content = GSON.toJson(variant).getBytes(StandardCharsets.UTF_8);
                Path file = folder.resolve(name);
                if (!Files.exists(file) || !Arrays.equals(content, Files.readAllBytes(file))) {
                    Files.write(file, content);
                    changed = true;
                }
            }
        }

        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) {
                if (!written.contains(file.getFileName().toString())) {
                    Files.delete(file);
                    changed = true;
                }
            }
        }

        changed |= writeFarmVariants(datapack, wildlife);
        return changed;
    }

    /**
     * Roadmap 11.5: the warm variants of the farm animals (brown eggs) and frogs (pearlescent froglight) under the
     * Mediterranean and tropical climates, the cold ones (blue eggs, verdant froglight) in the mountains, through the vanilla biome
     * tags that choose them.
     */
    private static boolean writeFarmVariants(Path datapack, boolean wildlife) throws IOException {
        Path tags = datapack.resolve("data").resolve("minecraft").resolve("tags").resolve("worldgen").resolve("biome");
        boolean changed = false;
        for (String tagName : List.of("spawns_warm_variant_farm_animals", "spawns_cold_variant_farm_animals", "spawns_warm_variant_frogs",
                                      "spawns_cold_variant_frogs")) {
            List<Climate> climates = tagName.contains("warm") ? List.of(Climate.DRY, Climate.TROPICAL, Climate.AMAZON) : List.of(Climate.MOUNTAIN, Climate.COLD);
            Path file = tags.resolve(tagName + ".json");
            if (!wildlife) {
                changed |= Files.deleteIfExists(file);
                continue;
            }
            JsonArray values = new JsonArray();
            for (Climate climate : climates) {
                BASES.stream().filter(base -> Climate.of(base).contains(climate)).forEach(base -> values.add(NAMESPACE + ":" + name(base, climate)));
            }
            JsonObject tag = new JsonObject();
            tag.addProperty("replace", false);
            tag.add("values", values);
            byte[] content = GSON.toJson(tag).getBytes(StandardCharsets.UTF_8);
            Files.createDirectories(tags);
            if (!Files.exists(file) || !Arrays.equals(content, Files.readAllBytes(file))) {
                Files.write(file, content);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Biome of a column: the variant of the base biome for the climate, or the base biome itself when it has no
     * variant (oceans) or the variant is not loaded.
     */
    public static Biome variant(Biome base, Climate climate) {
        Map<Biome, Map<Climate, Biome>> resolved = variants;
        if (resolved == null) {
            resolved = resolve();
            variants = resolved;
        }

        Map<Climate, Biome> climates = resolved.get(base);
        return climates == null ? base : climates.getOrDefault(climate, base);
    }

    /**
     * Every biome the provider can return: the vanilla ones and the loaded variants.
     */
    public static List<Biome> all() {
        List<Biome> biomes = new ArrayList<>(BiomeService.BIOMES);
        for (Biome base : BASES) {
            for (Climate climate : Climate.of(base)) {
                Biome variant = variant(base, climate);
                if (!biomes.contains(variant)) {
                    biomes.add(variant);
                }
            }
        }
        return biomes;
    }

    private static Map<Biome, Map<Climate, Biome>> resolve() {
        Registry<Biome> registry = RegistryAccess.registryAccess().getRegistry(RegistryKey.BIOME);
        Map<Biome, Map<Climate, Biome>> resolved = new HashMap<>();

        for (Biome base : BASES) {
            Map<Climate, Biome> climates = new EnumMap<>(Climate.class);
            for (Climate climate : Climate.of(base)) {
                Biome variant = registry.get(new NamespacedKey(NAMESPACE, name(base, climate)));
                if (variant != null) {
                    climates.put(climate, variant);
                }
            }
            resolved.put(base, climates);
        }

        return resolved;
    }

    private static String name(Biome base, Climate climate) {
        return base.getKey().getKey() + climate.suffix;
    }

    /**
     * Ids of the variants of the given land biomes, in every climate ({@code france:plains_dry}…).
     */
    static List<String> variantIds(List<Biome> bases) {
        List<String> ids = new ArrayList<>();
        for (Biome base : bases) {
            for (Climate climate : Climate.of(base)) {
                ids.add(NAMESPACE + ":" + name(base, climate));
            }
        }
        return ids;
    }

    /**
     * The land biomes that get variants.
     */
    static List<Biome> bases() {
        return BASES;
    }

    private static JsonObject readVanilla(Biome base) throws IOException {
        String resource = "data/minecraft/worldgen/biome/" + base.getKey().getKey() + ".json";
        try (InputStream in = MinecraftServer.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Vanilla biome not found in the server jar: " + resource);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    /**
     * Replaces the land animals of the biome by the wild ones, and takes the squid out of the rivers (the salmon stay).
     */
    private static void setAnimals(JsonObject biome, Biome base, Climate climate) {
        JsonObject attributes = biome.has("attributes") ? biome.getAsJsonObject("attributes") : new JsonObject();
        biome.add("attributes", attributes);

        if (!attributes.has(SPAWNS)) {
            JsonObject argument = new JsonObject();
            argument.add("spawn_costs", new JsonObject());
            argument.add("spawns_by_category", new JsonObject());
            JsonObject spawns = new JsonObject();
            spawns.add("argument", argument);
            spawns.addProperty("modifier", "overlay");
            attributes.add(SPAWNS, spawns);
        }

        JsonObject categories = attributes.getAsJsonObject(SPAWNS).getAsJsonObject("argument").getAsJsonObject("spawns_by_category");
        JsonArray creatures = new JsonArray();
        List<Spawn> animals = new ArrayList<>();
        if (climate.isTropical()) {
            animals.addAll((climate == Climate.AMAZON ? AMAZON_ANIMALS : TROPICAL_ANIMALS).getOrDefault(base, List.of()));
        } else {
            animals.addAll(Objects.requireNonNull(ANIMALS.get(base)));
            if (climate != Climate.COLD) { // No wild boar nor pheasant there: hares and foxes
                animals.addAll(WILD_FARM_ANIMALS.getOrDefault(base, List.of()));
            }
        }
        if (climate == Climate.MOUNTAIN) {
            animals.addAll(MOUNTAIN_ANIMALS.getOrDefault(base, List.of()));
            animals.addAll(MOUNTAIN_FARM_ANIMALS.getOrDefault(base, List.of()));
        }
        if (climate == Climate.DRY) {
            animals.addAll(DRY_ANIMALS.getOrDefault(base, List.of()));
        }
        animals.forEach(spawn -> creatures.add(spawn.json()));
        categories.add("creature", creatures);

        if (climate.isTropical()) {
            // Vanilla lists the ocelots of the jungle among the monsters: only those of the list above
            remove(categories, "monster", "ocelot");
            if (remove(categories, "water_ambient", "salmon")) {
                categories.getAsJsonArray("water_ambient").add(new Spawn("tropical_fish", 10, 2, 5).json());
            }
        }

        remove(categories, "water_creature", "squid");
    }

    /**
     * Takes an animal out of a spawn category.
     *
     * @return whether it was there
     */
    private static boolean remove(JsonObject categories, String category, String type) {
        if (!categories.has(category)) {
            return false;
        }
        JsonArray kept = new JsonArray();
        for (JsonElement entry : categories.getAsJsonArray(category)) {
            if (!("minecraft:" + type).equals(entry.getAsJsonObject().get("type").getAsString())) {
                kept.add(entry);
            }
        }
        boolean removed = kept.size() < categories.getAsJsonArray(category).size();
        categories.add(category, kept);
        return removed;
    }
}
