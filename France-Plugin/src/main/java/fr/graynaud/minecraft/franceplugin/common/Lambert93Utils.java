package fr.graynaud.minecraft.franceplugin.common;

import net.minecraft.world.level.ChunkPos;
import org.apache.commons.lang3.tuple.Pair;

public class Lambert93Utils {

    private Lambert93Utils() {
    }

    public static final int X_CENTER = 700_000;

    public static final int Z_CENTER = 6_600_000;

    public static final int MIN_X = 100_000;

    public static final int MAX_X = 1_250_000;

    public static final int MIN_Z = 6_000_000;

    public static final int MAX_Z = 7_100_000;

    public static int blockToLambertX(int blockX) {
        return blockX + X_CENTER;
    }

    public static int blockToLambertZ(int blockZ) {
        return Z_CENTER - blockZ;
    }

    public static int lambertToBlockX(int x) {
        return x - X_CENTER;
    }

    public static int lambertToBlockZ(int z) {
        return Z_CENTER - z;
    }

    public static boolean isRegionValid(Pair<Integer, Integer> region) {
        ChunkPos minRegion = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        ChunkPos maxRegion = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1);

        return Lambert93Utils.blockToLambertX(minRegion.getMinBlockX()) >= MIN_X && Lambert93Utils.blockToLambertX(maxRegion.getMinBlockX()) <= MAX_X &&
               Lambert93Utils.blockToLambertZ(maxRegion.getMaxBlockZ()) >= MIN_Z && Lambert93Utils.blockToLambertZ(minRegion.getMinBlockZ()) <= MAX_Z;
    }
}
