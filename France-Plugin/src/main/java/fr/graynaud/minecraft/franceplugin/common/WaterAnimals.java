package fr.graynaud.minecraft.franceplugin.common;

import io.papermc.paper.configuration.WorldConfiguration;
import io.papermc.paper.configuration.type.number.IntOr;
import org.bukkit.World;
import org.bukkit.craftbukkit.CraftWorld;

import java.util.OptionalInt;

/**
 * Roadmap 11.11: fish, squid and dolphins in the sea, the lakes and the rivers. The game only spawns them from 13 blocks
 * under the vanilla sea level (Y 63) up to that level, and the sea of this world is at Y {@code -1936}: they never came.
 * Paper has a setting for these two heights ({@code entities.spawning.wateranimal-spawn-height} of
 * {@code paper-world.yml}): they are opened to the whole world, whose lakes and rivers are at every altitude. The rest is
 * the vanilla spawning: species of the biome, mob caps, around the players.
 */
public final class WaterAnimals {

    private WaterAnimals() {
    }

    /**
     * Opens the heights, in memory only: a height written in the Paper configuration is kept.
     */
    public static void allowEverywhere(World world) {
        WorldConfiguration.Entities.Spawning.WaterAnimalSpawnHeight heights = ((CraftWorld) world).getHandle().paperConfig().entities.spawning.wateranimalSpawnHeight;
        if (heights.minimum.value().isEmpty()) {
            heights.minimum = new IntOr.Default(OptionalInt.of(world.getMinHeight()));
        }
        if (heights.maximum.value().isEmpty()) {
            heights.maximum = new IntOr.Default(OptionalInt.of(world.getMaxHeight()));
        }
    }
}
