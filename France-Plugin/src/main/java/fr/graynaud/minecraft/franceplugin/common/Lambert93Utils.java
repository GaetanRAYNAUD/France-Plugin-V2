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

    /**
     * Lambert 93 (EPSG:2154) to geographic coordinates, by the inverse of the Lambert conic conformal projection on
     * the GRS80 ellipsoid (IGN note NT/G 71, algorithms ALG0004 and ALG0001). RGF93 and WGS84 differ by less than one
     * metre, so the result can be used as GPS coordinates.
     *
     * @return {latitude, longitude} in decimal degrees
     */
    public static double[] lambertToWgs84(double x, double y) {
        double dx = x - LAMBERT_XS;
        double dy = y - LAMBERT_YS;
        double r = Math.hypot(dx, dy);
        double gamma = Math.atan2(dx, -dy);

        double longitude = LAMBERT_LON0 + gamma / LAMBERT_N;
        double isometricLatitude = -Math.log(r / LAMBERT_C) / LAMBERT_N;

        double latitude = 2 * Math.atan(Math.exp(isometricLatitude)) - Math.PI / 2;
        for (int i = 0; i < 20; i++) {
            double eSin = GRS80_E * Math.sin(latitude);
            double next = 2 * Math.atan(Math.pow((1 + eSin) / (1 - eSin), GRS80_E / 2) * Math.exp(isometricLatitude)) - Math.PI / 2;
            if (Math.abs(next - latitude) < 1e-12) {
                latitude = next;
                break;
            }
            latitude = next;
        }

        return new double[] {Math.toDegrees(latitude), Math.toDegrees(longitude)};
    }

    /**
     * Geographic coordinates (WGS84 / RGF93) to Lambert 93 (EPSG:2154), by the Lambert conic conformal projection on the
     * GRS80 ellipsoid (IGN note NT/G 71, algorithms ALG0001 and ALG0003). Inverse of {@link #lambertToWgs84}.
     *
     * @return {x, y} in metres
     */
    public static double[] wgs84ToLambert(double latitude, double longitude) {
        double phi = Math.toRadians(latitude);
        double eSin = GRS80_E * Math.sin(phi);
        double isometricLatitude = Math.log(Math.tan(Math.PI / 4 + phi / 2) * Math.pow((1 - eSin) / (1 + eSin), GRS80_E / 2));
        double r = LAMBERT_C * Math.exp(-LAMBERT_N * isometricLatitude);
        double gamma = LAMBERT_N * (Math.toRadians(longitude) - LAMBERT_LON0);

        return new double[] {LAMBERT_XS + r * Math.sin(gamma), LAMBERT_YS - r * Math.cos(gamma)};
    }

    private static final double GRS80_E = 0.0818191910428158;

    private static final double LAMBERT_N = 0.7256077650532670;

    private static final double LAMBERT_C = 11_754_255.426096;

    private static final double LAMBERT_XS = 700_000;

    private static final double LAMBERT_YS = 12_655_612.049876;

    private static final double LAMBERT_LON0 = Math.toRadians(3);

    public static boolean isRegionValid(Pair<Integer, Integer> region) {
        ChunkPos minRegion = ChunkPos.minFromRegion(region.getKey(), region.getValue());
        ChunkPos maxRegion = ChunkPos.maxFromRegion(region.getKey() + 1, region.getValue() + 1);

        return Lambert93Utils.blockToLambertX(minRegion.getMinBlockX()) >= MIN_X && Lambert93Utils.blockToLambertX(maxRegion.getMinBlockX()) <= MAX_X &&
               Lambert93Utils.blockToLambertZ(maxRegion.getMaxBlockZ()) >= MIN_Z && Lambert93Utils.blockToLambertZ(minRegion.getMinBlockZ()) <= MAX_Z;
    }
}
