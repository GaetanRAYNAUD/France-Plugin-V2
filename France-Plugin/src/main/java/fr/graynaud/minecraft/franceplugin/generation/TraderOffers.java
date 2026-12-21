package fr.graynaud.minecraft.franceplugin.generation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Roadmap 11.5: the wandering trader also sells, for emeralds, the natural things of other climates that metropolitan
 * France does not have, so that every item can be had. It already sells the saplings of the exotic trees (cherry,
 * jungle, mangrove, pale oak, poplar), coral blocks, cactus, red sand… in vanilla; these offers are added to its common
 * ones, through the datapack: trades are data in Minecraft 26. So are a few natural things found in a single region
 * (tuff of the ophiolites, calcite of the chalk, basalt of the volcanoes, the subalpine berries and azaleas, the
 * turtles of the Mediterranean, snow), rare for a player who lives elsewhere.
 * <p>
 * Roadmap 11.7: what only the archaeology gives (pottery sherds, the trims of the trail ruins, the relic disc, the
 * sniffer egg, whose sniffer digs the torchflower seeds and pitcher pods) is sold too, dearer, among its uncommon offers
 * (2 drawn from about 50), for the players far from the archaeological sites.
 * <p>
 * Roadmap 11.10: so is what only the structures left out of this world give (temples, outpost, mansion, stronghold,
 * igloo, mineshaft), dearer still: once per trader, for 32 to 64 emeralds.
 */
public final class TraderOffers {

    /**
     * Item given, how many, the price in emeralds and how many times it can be bought.
     */
    private record Offer(String item, int count, int price, int uses) {

        String json() {
            return """
                   {
                     "gives": {
                       "count": %d,
                       "id": "minecraft:%s"
                     },
                     "max_uses": %d,
                     "reputation_discount": 0.05,
                     "wants": {
                       "count": %d,
                       "id": "minecraft:emerald"
                     }
                   }
                   """.formatted(count, item, uses, price);
        }
    }

    private static final List<Offer> OFFERS = List.of(new Offer("cocoa_beans", 3, 1, 8), new Offer("glow_berries", 3, 2, 6),
                                                      new Offer("tube_coral", 1, 2, 6), new Offer("brain_coral", 1, 2, 6),
                                                      new Offer("bubble_coral", 1, 2, 6), new Offer("fire_coral", 1, 2, 6),
                                                      new Offer("horn_coral", 1, 2, 6), new Offer("tube_coral_fan", 1, 2, 6),
                                                      new Offer("brain_coral_fan", 1, 2, 6), new Offer("bubble_coral_fan", 1, 2, 6),
                                                      new Offer("fire_coral_fan", 1, 2, 6), new Offer("horn_coral_fan", 1, 2, 6),
                                                      new Offer("mycelium", 2, 3, 5), new Offer("resin_clump", 2, 2, 6),
                                                      new Offer("armadillo_scute", 1, 3, 4), new Offer("cinnabar", 4, 1, 8),
                                                      new Offer("red_shrub", 1, 1, 8), new Offer("axolotl_bucket", 1, 5, 2),
                                                      // Found in a single region of France: rare for most players
                                                      new Offer("tuff", 8, 1, 8), new Offer("calcite", 8, 1, 8),
                                                      new Offer("basalt", 8, 1, 8), new Offer("sweet_berries", 4, 1, 8),
                                                      new Offer("azalea", 1, 2, 6), new Offer("flowering_azalea", 1, 2, 6),
                                                      new Offer("cobweb", 2, 3, 4), new Offer("turtle_scute", 1, 4, 4),
                                                      new Offer("snow_block", 4, 1, 8));

    private static final List<String> SHERDS = List.of("angler", "archer", "arms_up", "blade", "brewer", "burn", "danger", "explorer", "friend",
                                                       "heart", "heartbreak", "howl", "miner", "mourner", "plenty", "prize", "sheaf",
                                                       "shelter", "skull", "snort");

    private static final List<Offer> ARCHAEOLOGY = Stream.concat(
            SHERDS.stream().map(sherd -> new Offer(sherd + "_pottery_sherd", 1, 6, 2)),
            Stream.of(new Offer("host_armor_trim_smithing_template", 1, 16, 1), new Offer("raiser_armor_trim_smithing_template", 1, 16, 1),
                      new Offer("shaper_armor_trim_smithing_template", 1, 16, 1), new Offer("wayfinder_armor_trim_smithing_template", 1, 16, 1),
                      new Offer("music_disc_relic", 1, 20, 1), new Offer("sniffer_egg", 1, 24, 1))).toList();

    private static final List<Offer> STRUCTURES = List.of(new Offer("dune_armor_trim_smithing_template", 1, 32, 1),
                                                          new Offer("wild_armor_trim_smithing_template", 1, 32, 1),
                                                          new Offer("eye_armor_trim_smithing_template", 1, 40, 1),
                                                          new Offer("sentry_armor_trim_smithing_template", 1, 32, 1),
                                                          new Offer("vex_armor_trim_smithing_template", 1, 40, 1),
                                                          new Offer("music_disc_flurry", 1, 32, 1), new Offer("music_disc_bounce", 1, 32, 1),
                                                          new Offer("totem_of_undying", 1, 64, 1));

    private TraderOffers() {
    }

    /**
     * Writes the offers into the datapack, and the tag that adds them to the common offers of the trader; removes them
     * when {@code enabled} is false.
     *
     * @return whether a file changed: the datapack is read only at startup
     */
    public static boolean write(Path datapack, boolean enabled) throws IOException {
        Path folder = datapack.resolve("data").resolve("france").resolve("villager_trade").resolve("wandering_trader");
        Path tags = datapack.resolve("data").resolve("minecraft").resolve("tags").resolve("villager_trade").resolve("wandering_trader");
        Path tag = tags.resolve("common.json");
        Path uncommon = tags.resolve("uncommon.json");
        boolean changed = false;
        List<String> written = new ArrayList<>();

        if (enabled) {
            Files.createDirectories(folder);
            Files.createDirectories(tags);
            changed |= pool(folder, tag, OFFERS, written);
            changed |= pool(folder, uncommon, Stream.concat(ARCHAEOLOGY.stream(), STRUCTURES.stream()).toList(), written);
        } else {
            changed |= Files.deleteIfExists(tag);
            changed |= Files.deleteIfExists(uncommon);
        }

        if (Files.isDirectory(folder)) {
            try (var files = Files.list(folder)) {
                for (Path file : files.toList()) {
                    if (!written.contains(file.getFileName().toString())) {
                        Files.delete(file);
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }

    /**
     * Writes the offers and the tag that adds them to one pool of the trader.
     */
    private static boolean pool(Path folder, Path tag, List<Offer> offers, List<String> written) throws IOException {
        boolean changed = false;
        List<String> values = new ArrayList<>();
        for (Offer offer : offers) {
            String name = "emerald_" + offer.item() + ".json";
            written.add(name);
            values.add("    \"france:wandering_trader/emerald_" + offer.item() + "\"");
            changed |= sync(folder.resolve(name), offer.json());
        }
        return changed | sync(tag, "{\n  \"replace\": false,\n  \"values\": [\n" + String.join(",\n", values) + "\n  ]\n}\n");
    }

    private static boolean sync(Path file, String text) throws IOException {
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        if (Files.exists(file) && Arrays.equals(content, Files.readAllBytes(file))) {
            return false;
        }
        Files.write(file, content);
        return true;
    }
}
