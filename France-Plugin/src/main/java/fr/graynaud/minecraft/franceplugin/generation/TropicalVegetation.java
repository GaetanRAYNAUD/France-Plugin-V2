package fr.graynaud.minecraft.franceplugin.generation;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.VegetationService;
import net.minecraft.core.BlockPos;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.TreeType;
import org.bukkit.block.Biome;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bamboo;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.generator.LimitedRegion;

import java.awt.Color;
import java.util.Random;

/**
 * Plants of the tropical territories (roadmap 11.8, docs/dom-tom.md), in place of those of {@link FranceBlockPopulator}:
 * jungle with its lianas and its cocoa, cloud forests, acacias of the savannas, bamboo groves, mangroves, heaths of the high
 * volcanoes, coconut palms of the beaches. The biome of the tile, chosen by the server from the rain, the altitude and the
 * vegetation maps, says which. The corals are in {@link CoralReefs}.
 */
final class TropicalVegetation {

    private static final GroundService GROUND_SERVICE = GroundService.getInstance();

    private static final BiomeService BIOME_SERVICE = BiomeService.getInstance();

    private static final VegetationService VEGETATION_SERVICE = VegetationService.getInstance();

    /**
     * One tree every {@code n} columns.
     */
    private static final int JUNGLE_RARITY = 18;

    private static final int CLOUD_FOREST_RARITY = 24;

    private static final int DRY_FOREST_RARITY = 50;

    private static final int MANGROVE_RARITY = 18;

    /**
     * Same in an open forest.
     */
    private static final int OPEN_RARITY = 90;

    /**
     * Lone acacias of the savanna, and bushy trees of the open wet ground.
     */
    private static final int SAVANNA_TREE_RARITY = 1500;

    private static final int EDGE_TREE_RARITY = 400;

    private static final int PALM_RARITY = 130;

    private static final int WILD_MELON_RARITY = 5000;

    private static final Leaves PALM_LEAVES;

    private static final Leaves BUSH_LEAVES;

    static {
        PALM_LEAVES = (Leaves) Material.JUNGLE_LEAVES.createBlockData();
        PALM_LEAVES.setPersistent(true);
        BUSH_LEAVES = (Leaves) Material.ACACIA_LEAVES.createBlockData();
        BUSH_LEAVES.setPersistent(true);
    }

    private TropicalVegetation() {
    }

    /**
     * Whether a chunk takes the tropical plants, from one of its blocks.
     */
    static boolean covers(int blockX, int blockZ) {
        Territory territory = Territory.at(blockX, blockZ);
        return territory != null && territory.isReady() && territory.isTropical();
    }

    /**
     * Height in metres of the vegetation at a column: measured by the LiDAR HD, or a plausible one where it has not flown
     * (Martinique, Mayotte, French Guiana): the canopy of the Guianese forest is at 25 to 35 m, that of the islands half as
     * high, in patches of some 40 blocks.
     */
    static int canopy(BlockPos pos, int vegetation) {
        int measured = VegetationService.canopy(vegetation);
        if (measured >= 0) {
            return measured;
        }
        double patch = patches(pos.getX(), pos.getZ(), 40, 0x43414E4FL);
        return (int) (Territory.at(pos.getX(), pos.getZ()) == Territory.GUF ? 14 + 22 * patch : 6 + 18 * patch);
    }

    /**
     * One tree every {@code n} columns of a forest: also for the distant view ({@link LodTile}).
     */
    static int treeRarity(Color ground, Biome biome) {
        int rarity = Biome.SAVANNA.equals(biome) ? DRY_FOREST_RARITY
                                                 : Biome.FOREST.equals(biome) ? CLOUD_FOREST_RARITY : Biome.MANGROVE_SWAMP.equals(biome) ? MANGROVE_RARITY : JUNGLE_RARITY;
        return GroundService.OPEN_FOREST_COLOR.equals(ground) ? Math.max(rarity, OPEN_RARITY) : rarity;
    }

    /**
     * Trees of a land column: those of the forests, the bushes of the heaths, a few lone trees elsewhere.
     */
    static void tree(Random random, LimitedRegion region, BlockPos pos, int surface, Color ground) {
        Biome biome = BIOME_SERVICE.getData(pos);
        TreeType type = null;

        if (FranceBlockPopulator.isForest(ground)) {
            if (random.nextInt(treeRarity(ground, biome)) != 0) {
                return;
            }
            int canopy = canopy(pos, VEGETATION_SERVICE.getData(pos));
            type = canopy < FranceBlockPopulator.MIN_CANOPY ? null : forestTree(random, biome, canopy);
        } else if (GroundService.BUSH_COLOR.equals(ground)) {
            if (Biome.SAVANNA.equals(biome)) {
                type = random.nextInt(250) == 0 ? TreeType.ACACIA : null;
            } else if (!Biome.MEADOW.equals(biome) && !Biome.WINDSWEPT_HILLS.equals(biome)) {
                type = random.nextInt(45) == 0 ? TreeType.JUNGLE_BUSH : random.nextInt(300) == 0 ? TreeType.SMALL_JUNGLE : null;
            }
        } else if (Biome.SAVANNA.equals(biome)) {
            type = random.nextInt(SAVANNA_TREE_RARITY) == 0 ? TreeType.ACACIA : null;
        } else if (Biome.SPARSE_JUNGLE.equals(biome)) {
            type = random.nextInt(EDGE_TREE_RARITY) == 0 ? random.nextInt(3) == 0 ? TreeType.SMALL_JUNGLE : TreeType.JUNGLE_BUSH : null;
        } else if (Biome.BEACH.equals(biome) && random.nextInt(PALM_RARITY) == 0 && !nearWater(pos, 3)
                   && Material.SAND.equals(region.getType(pos.getX(), surface, pos.getZ()))) {
            palm(random, region, pos.getX(), surface + 1, pos.getZ());
            return;
        }

        if (type == null || nextToWater(pos)) {
            return;
        }
        Material soil = region.getType(pos.getX(), surface, pos.getZ());
        if (soil != Material.GRASS_BLOCK && soil != Material.PODZOL && soil != Material.MUD || !region.getType(pos.getX(), surface + 1, pos.getZ()).isAir()) {
            return;
        }
        region.generateTree(new Location(region.getWorld(), pos.getX(), surface + 1, pos.getZ()), random, type,
                            state -> !GroundService.isWater(GROUND_SERVICE.getData(state.getLocation())) || Biome.MANGROVE_SWAMP.equals(biome));
    }

    private static TreeType forestTree(Random random, Biome biome, int canopy) {
        boolean low = canopy < FranceBlockPopulator.LOW_CANOPY;
        boolean high = canopy >= FranceBlockPopulator.HIGH_CANOPY;
        int roll = random.nextInt(100);
        if (Biome.MANGROVE_SWAMP.equals(biome)) {
            return high || !low && roll < 40 ? TreeType.TALL_MANGROVE : TreeType.MANGROVE;
        }
        if (Biome.SAVANNA.equals(biome)) {
            return low && roll < 40 ? TreeType.JUNGLE_BUSH : roll < 85 ? TreeType.ACACIA : TreeType.TREE;
        }
        if (Biome.TAIGA.equals(biome)) { // The cryptomerias of Réunion
            return high ? TreeType.TALL_REDWOOD : TreeType.REDWOOD;
        }
        if (Biome.FOREST.equals(biome)) { // Cloud forest: tamarins (acacias) over gnarled small trees and tree ferns
            return low && roll < 50 ? TreeType.JUNGLE_BUSH : roll < 35 ? TreeType.ACACIA : roll < 45 ? TreeType.AZALEA : high ? TreeType.DARK_OAK : TreeType.TREE;
        }
        if (low) {
            return roll < 70 ? TreeType.JUNGLE_BUSH : TreeType.SMALL_JUNGLE;
        }
        if (high && roll < (canopy >= FranceBlockPopulator.GIANT_CANOPY ? 30 : 15)) {
            return TreeType.JUNGLE;
        }
        return roll < 45 ? TreeType.JUNGLE_BUSH : TreeType.COCOA_TREE;
    }

    /**
     * The ground cover of a land column, by biome, per thousand columns.
     */
    static void plant(Random random, LimitedRegion region, BlockPos pos, int surface, Color ground) {
        int x = pos.getX();
        int z = pos.getZ();
        Material soil = region.getType(x, surface, z);
        if (soil != Material.GRASS_BLOCK && soil != Material.PODZOL && soil != Material.MUD || !region.getType(x, surface + 1, z).isAir()) {
            return;
        }

        Biome biome = BIOME_SERVICE.getData(pos);
        int roll = random.nextInt(1000);
        boolean bushes = GroundService.BUSH_COLOR.equals(ground);
        Material plant;
        if (Biome.MANGROVE_SWAMP.equals(biome)) {
            plant = roll < 40 ? Material.MOSS_CARPET : roll < 55 ? Material.MANGROVE_PROPAGULE : null;
        } else if (Biome.BAMBOO_JUNGLE.equals(biome)) {
            if (roll < 220) {
                bamboo(random, region, x, surface, z);
                return;
            }
            plant = roll < 300 ? Material.FERN : roll < 360 ? Material.SHORT_GRASS : null;
        } else if (Biome.SAVANNA.equals(biome)) {
            if (bushes && roll < 70) {
                shrub(random, region, x, surface + 1, z);
                return;
            }
            plant = roll < 75 ? Material.BUSH : roll < 80 ? Material.DEAD_BUSH : roll < 130 ? Material.TALL_DRY_GRASS : roll < 260 ? Material.SHORT_DRY_GRASS
                    : roll < 400 ? Material.SHORT_GRASS : roll < 430 ? Material.TALL_GRASS : null;
        } else if (Biome.MEADOW.equals(biome) || Biome.WINDSWEPT_HILLS.equals(biome)) { // Heaths of the high volcanoes: branles and tree heathers
            int thick = bushes ? 180 : 60;
            plant = roll < thick ? Material.BUSH : roll < thick + 25 ? Material.AZALEA : roll < thick + 30 ? Material.FLOWERING_AZALEA
                    : roll < thick + 80 ? Material.FERN : roll < thick + 230 ? Material.SHORT_GRASS : null;
        } else if (Biome.FOREST.equals(biome)) { // Mosses and ferns of the cloud forest
            plant = roll < 130 ? Material.FERN : roll < 160 ? Material.LARGE_FERN : roll < 250 ? Material.MOSS_CARPET : roll < 290 ? Material.SHORT_GRASS
                    : roll < 294 ? Material.BLUE_ORCHID : null;
        } else if (Biome.TAIGA.equals(biome)) {
            plant = roll < 60 ? Material.FERN : roll < 80 ? Material.SHORT_GRASS : null;
        } else {
            if (Biome.SPARSE_JUNGLE.equals(biome) && random.nextInt(WILD_MELON_RARITY) == 0) {
                region.setType(x, surface + 1, z, Material.MELON);
                return;
            }
            boolean open = !FranceBlockPopulator.isForest(ground);
            plant = roll < 90 ? Material.FERN : roll < 120 ? Material.LARGE_FERN : roll < 126 ? Material.BLUE_ORCHID : roll < (open ? 330 : 200) ? Material.SHORT_GRASS
                    : roll < (open ? 390 : 215) ? Material.TALL_GRASS : roll < (open ? 410 : 245) ? Material.BUSH : null;
        }

        if (plant == Material.TALL_GRASS || plant == Material.LARGE_FERN) {
            if (region.isInRegion(x, surface + 2, z) && region.getType(x, surface + 2, z).isAir()) {
                region.setBlockData(x, surface + 1, z, plant.createBlockData());
                region.setBlockData(x, surface + 2, z, plant.createBlockData(data -> ((Bisected) data).setHalf(Bisected.Half.TOP)));
            }
        } else if (plant != null) {
            region.setType(x, surface + 1, z, plant);
        }
    }

    /**
     * A culm of bamboo of 6 to 15 blocks, its leaves at the top, on podzol.
     */
    private static void bamboo(Random random, LimitedRegion region, int x, int surface, int z) {
        int height = 6 + random.nextInt(10);
        for (int i = 1; i <= height; i++) {
            if (!region.isInRegion(x, surface + i, z) || !region.getType(x, surface + i, z).isAir()) {
                height = i - 1;
                break;
            }
        }
        if (height < 3) {
            return;
        }
        if (region.getType(x, surface, z) == Material.GRASS_BLOCK) {
            region.setType(x, surface, z, Material.PODZOL);
        }
        for (int i = 1; i <= height; i++) {
            Bamboo culm = (Bamboo) Material.BAMBOO.createBlockData();
            culm.setAge(1);
            culm.setLeaves(i == height ? Bamboo.Leaves.LARGE : i >= height - 2 ? Bamboo.Leaves.SMALL : Bamboo.Leaves.NONE);
            culm.setStage(1); // full grown
            region.setBlockData(x, surface + i, z, culm);
        }
    }

    /**
     * A thorny shrub of the dry coasts: a few leaves on the ground.
     */
    private static void shrub(Random random, LimitedRegion region, int x, int y, int z) {
        for (int[] offset : new int[][]{{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}}) {
            int bx = x + offset[0];
            int by = y + offset[1];
            int bz = z + offset[2];
            if ((offset[0] == 0 && offset[1] == 0 && offset[2] == 0 || random.nextInt(3) == 0) && region.isInRegion(bx, by, bz) && region.getType(bx, by, bz).isAir()
                && region.getType(bx, by - 1, bz).isSolid()) {
                region.setBlockData(bx, by, bz, BUSH_LEAVES);
            }
        }
    }

    /**
     * A coconut palm: a thin trunk of 6 to 9 logs leaning towards one side, and eight drooping fronds.
     */
    private static void palm(Random random, LimitedRegion region, int x, int y, int z) {
        int height = 6 + random.nextInt(4);
        int leanX = random.nextInt(3) - 1;
        int leanZ = leanX == 0 ? random.nextBoolean() ? 1 : -1 : 0;
        int top = y + height - 1;
        if (!region.isInRegion(x + 4 * leanX, top + 1, z + 4 * leanZ) || !region.getType(x, y, z).isAir()) {
            return;
        }
        for (int i = 0; i < height; i++) {
            int lean = i < height / 3 ? 0 : i < 2 * height / 3 ? 1 : 2;
            int tx = x + leanX * lean;
            int tz = z + leanZ * lean;
            if (region.isInRegion(tx, y + i, tz)) {
                region.setType(tx, y + i, tz, Material.JUNGLE_LOG);
            }
        }
        int cx = x + 2 * leanX;
        int cz = z + 2 * leanZ;
        frond(region, cx, top + 1, cz);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                frond(region, cx + dx, top + 1, cz + dz);
                frond(region, cx + 2 * dx, top, cz + 2 * dz);
                if (dx == 0 || dz == 0) {
                    frond(region, cx + 2 * dx, top + 1, cz + 2 * dz);
                    frond(region, cx + 3 * dx, top, cz + 3 * dz);
                    frond(region, cx + 3 * dx, top - 1, cz + 3 * dz);
                }
            }
        }
    }

    private static void frond(LimitedRegion region, int x, int y, int z) {
        if (region.isInRegion(x, y, z) && region.getType(x, y, z).isAir()) {
            region.setBlockData(x, y, z, PALM_LEAVES);
        }
    }

    private static boolean nextToWater(BlockPos pos) {
        return !Biome.MANGROVE_SWAMP.equals(BIOME_SERVICE.getData(pos)) && nearWater(pos, 1);
    }

    private static boolean nearWater(BlockPos pos, int distance) {
        for (BlockPos neighbour : new BlockPos[]{pos.east(distance), pos.west(distance), pos.north(distance), pos.south(distance)}) {
            if (GroundService.isWater(GROUND_SERVICE.getData(neighbour))) {
                return true;
            }
        }
        return false;
    }

    /**
     * A smooth noise between 0 and 1 that depends on the place alone, in patches of about {@code size} blocks: the same in
     * the chunks, the distant view and on both sides of a chunk border.
     */
    static double patches(int x, int z, int size, long salt) {
        int cellX = Math.floorDiv(x, size);
        int cellZ = Math.floorDiv(z, size);
        double u = smooth((x - cellX * size) / (double) size);
        double v = smooth((z - cellZ * size) / (double) size);
        double north = corner(cellX, cellZ, salt) * (1 - u) + corner(cellX + 1, cellZ, salt) * u;
        double south = corner(cellX, cellZ + 1, salt) * (1 - u) + corner(cellX + 1, cellZ + 1, salt) * u;
        return north * (1 - v) + south * v;
    }

    private static double smooth(double t) {
        return t * t * (3 - 2 * t);
    }

    private static double corner(int x, int z, long salt) {
        long hash = (x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt) * 0xFF51AFD7ED558CCDL;
        hash = (hash ^ hash >>> 33) * 0xC4CEB9FE1A85EC53L;
        return (hash >>> 40) / (double) (1 << 24);
    }
}
