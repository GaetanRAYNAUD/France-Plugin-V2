package fr.graynaud.minecraft.francepluginserver.projection;

/**
 * UTM on the GRS80 ellipsoid (overseas territories), by the series of Krüger to the third order: under a millimetre in a
 * zone. The same formulas as the plugin's {@code UtmProjection}.
 *
 * @param centralMeridian longitude of the middle of the zone, in degrees
 * @param south           whether the zone lies in the southern hemisphere (northings counted from 10,000 km)
 */
public record Utm(double centralMeridian, boolean south) implements Projection {

    private static final double N = 1 / (2 * 298.257222101 - 1);

    private static final double SCALE = 0.9996 * 6_378_137 / (1 + N) * (1 + N * N / 4 + N * N * N * N / 64);

    private static final double[] BETA = {N / 2 - 2 * N * N / 3 + 37 * N * N * N / 96, N * N / 48 + N * N * N / 15, 17 * N * N * N / 480};

    private static final double[] DELTA = {2 * N - 2 * N * N / 3 - 2 * N * N * N, 7 * N * N / 3 - 8 * N * N * N / 5, 56 * N * N * N / 15};

    @Override
    public double[] toWgs84(double x, double y) {
        double xi = (y - (this.south ? 10_000_000 : 0)) / SCALE;
        double eta = (x - 500_000) / SCALE;
        double xi0 = xi;
        double eta0 = eta;
        for (int j = 1; j <= BETA.length; j++) {
            xi0 -= BETA[j - 1] * Math.sin(2 * j * xi) * Math.cosh(2 * j * eta);
            eta0 -= BETA[j - 1] * Math.cos(2 * j * xi) * Math.sinh(2 * j * eta);
        }

        double chi = Math.asin(Math.sin(xi0) / Math.cosh(eta0));
        double latitude = chi;
        for (int j = 1; j <= DELTA.length; j++) {
            latitude += DELTA[j - 1] * Math.sin(2 * j * chi);
        }
        double longitude = Math.atan2(Math.sinh(eta0), Math.cos(xi0));
        return new double[]{Math.toDegrees(latitude), this.centralMeridian + Math.toDegrees(longitude)};
    }
}
