package fr.graynaud.minecraft.francepluginserver.projection;

/**
 * Lambert 93 (EPSG:2154) to geographic coordinates, the same formulas as the plugin's {@code Lambert93Utils}.
 */
public final class Lambert93 {

    private static final double GRS80_E = 0.0818191910428158;

    private static final double N = 0.7256077650532670;

    private static final double C = 11_754_255.426096;

    private static final double XS = 700_000;

    private static final double YS = 12_655_612.049876;

    private static final double LON0 = Math.toRadians(3);

    private Lambert93() {
    }

    /**
     * Inverse of the Lambert conic conformal projection on the GRS80 ellipsoid (IGN note NT/G 71, algorithms ALG0004 and
     * ALG0001). RGF93 and WGS84 differ by less than one metre.
     *
     * @return {latitude, longitude} in decimal degrees
     */
    public static double[] toWgs84(double x, double y) {
        double dx = x - XS;
        double dy = y - YS;
        double r = Math.hypot(dx, dy);
        double gamma = Math.atan2(dx, -dy);
        double longitude = LON0 + gamma / N;
        double isometricLatitude = -Math.log(r / C) / N;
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

        return new double[]{Math.toDegrees(latitude), Math.toDegrees(longitude)};
    }
}
