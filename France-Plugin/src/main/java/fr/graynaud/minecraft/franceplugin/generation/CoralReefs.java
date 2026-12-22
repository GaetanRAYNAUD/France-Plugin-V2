package fr.graynaud.minecraft.franceplugin.generation;

import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.SeaPickle;
import org.bukkit.generator.LimitedRegion;

import java.util.Random;

/**
 * Corals of the warm shallow seas (roadmap 11.8), wherever the server writes the {@code warm_ocean} biome: under 15 m of
 * water, on the coasts where reefs grow. Patches of reef between stretches of sand: domes, branching corals and fans of the
 * five species. Vanilla lays them in its decoration step, which does not run here.
 */
final class CoralReefs {

    private static final Material[] BLOCKS = {Material.TUBE_CORAL_BLOCK, Material.BRAIN_CORAL_BLOCK, Material.BUBBLE_CORAL_BLOCK, Material.FIRE_CORAL_BLOCK,
                                              Material.HORN_CORAL_BLOCK};

    private static final Material[] CORALS = {Material.TUBE_CORAL, Material.BRAIN_CORAL, Material.BUBBLE_CORAL, Material.FIRE_CORAL, Material.HORN_CORAL};

    private static final Material[] FANS = {Material.TUBE_CORAL_FAN, Material.BRAIN_CORAL_FAN, Material.BUBBLE_CORAL_FAN, Material.FIRE_CORAL_FAN,
                                            Material.HORN_CORAL_FAN};

    private static final Material[] WALL_FANS = {Material.TUBE_CORAL_WALL_FAN, Material.BRAIN_CORAL_WALL_FAN, Material.BUBBLE_CORAL_WALL_FAN,
                                                 Material.FIRE_CORAL_WALL_FAN, Material.HORN_CORAL_WALL_FAN};

    private static final BlockFace[] SIDES = {BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    /**
     * Value of the noise from which the bed is reef: about a third of it.
     */
    private static final double REEF = 0.58;

    private CoralReefs() {
    }

    /**
     * @param bed Y of the bed
     * @param top Y of the surface of the water: the corals stay under it
     */
    static void grow(Random random, LimitedRegion region, int x, int bed, int z, int top) {
        if (top - bed < 1 || region.getType(x, bed + 1, z) != Material.WATER) {
            return;
        }

        double reef = TropicalVegetation.patches(x, z, 28, 0x434F5241L);
        int roll = random.nextInt(1000);
        if (reef < REEF) {
            if (roll < 6) {
                plant(random, region, x, bed + 1, z, random.nextInt(CORALS.length));
            }
            return;
        }

        // One species rules over a few metres, others mix in
        int species = random.nextInt(4) == 0 ? random.nextInt(BLOCKS.length)
                                             : (int) Math.min(BLOCKS.length - 1, TropicalVegetation.patches(x, z, 9, 0x53504543L) * BLOCKS.length);
        if (roll < 25) {
            dome(random, region, x, bed, z, top, species);
        } else if (roll < 50) {
            branches(random, region, x, bed, z, top, species);
        } else if (roll < 170) {
            block(region, x, bed + 1, z, top, species);
            plant(random, region, x, bed + 2, z, species);
        } else if (roll < 330) {
            plant(random, region, x, bed + 1, z, species);
        }
    }

    private static void dome(Random random, LimitedRegion region, int x, int bed, int z, int top, int species) {
        double radius = 1.3 + random.nextDouble() * 1.7;
        int r = (int) Math.ceil(radius);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = 0; dy <= r; dy++) {
                    double distance = Math.sqrt(dx * dx + dy * dy * 1.5 + dz * dz) + random.nextDouble() * 0.4;
                    if (distance <= radius) {
                        block(region, x + dx, bed + dy, z + dz, top, species);
                    }
                }
                if (random.nextInt(3) == 0) {
                    int y = Math.min(bed + r + 1, top);
                    while (y > bed && region.isInRegion(x + dx, y, z + dz) && region.getType(x + dx, y, z + dz) == Material.WATER) {
                        y--;
                    }
                    plant(random, region, x + dx, y + 1, z + dz, species);
                }
            }
        }
    }

    /**
     * A stem with two or three arms, fans on their sides.
     */
    private static void branches(Random random, LimitedRegion region, int x, int bed, int z, int top, int species) {
        int height = 1 + random.nextInt(3);
        for (int i = 1; i <= height; i++) {
            block(region, x, bed + i, z, top, species);
        }
        int first = random.nextInt(4);
        int arms = 2 + random.nextInt(2);
        for (int arm = 0; arm < arms; arm++) {
            BlockFace side = SIDES[(first + arm) % 4];
            int ax = x + side.getModX();
            int az = z + side.getModZ();
            int y = bed + height;
            int length = 1 + random.nextInt(3);
            block(region, ax, y, az, top, species);
            for (int i = 1; i <= length; i++) {
                block(region, ax, y + i, az, top, species);
            }
            plant(random, region, ax, y + length + 1, az, species);
            wallFan(region, ax + side.getModX(), y, az + side.getModZ(), side, species, top);
        }
        plant(random, region, x, bed + height + 1, z, species);
    }

    private static void block(LimitedRegion region, int x, int y, int z, int top, int species) {
        // Always a block of water above: no coral dries out at the surface
        if (y < top && region.isInRegion(x, y, z)) {
            Material here = region.getType(x, y, z);
            if ((here == Material.WATER || here == Material.SAND || here == Material.GRAVEL) && region.getType(x, y + 1, z) != Material.AIR) {
                region.setType(x, y, z, BLOCKS[species]);
            }
        }
    }

    /**
     * A coral, a fan or sea pickles standing on the block below, under water.
     */
    private static void plant(Random random, LimitedRegion region, int x, int y, int z, int species) {
        if (!region.isInRegion(x, y, z) || region.getType(x, y, z) != Material.WATER || !region.getType(x, y - 1, z).isOccluding()) {
            return;
        }
        int roll = random.nextInt(10);
        if (roll == 0) {
            region.setBlockData(x, y, z, Material.SEA_PICKLE.createBlockData(data -> {
                ((SeaPickle) data).setPickles(1 + random.nextInt(4));
                ((Waterlogged) data).setWaterlogged(true);
            }));
        } else {
            region.setBlockData(x, y, z, (roll < 6 ? CORALS : FANS)[species].createBlockData(data -> ((Waterlogged) data).setWaterlogged(true)));
        }
    }

    private static void wallFan(LimitedRegion region, int x, int y, int z, BlockFace side, int species, int top) {
        if (y < top && region.isInRegion(x, y, z) && region.getType(x, y, z) == Material.WATER
            && region.getType(x - side.getModX(), y, z - side.getModZ()) == BLOCKS[species]) {
            region.setBlockData(x, y, z, WALL_FANS[species].createBlockData(data -> {
                ((Directional) data).setFacing(side);
                ((Waterlogged) data).setWaterlogged(true);
            }));
        }
    }
}
