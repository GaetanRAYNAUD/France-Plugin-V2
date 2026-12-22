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

    private static final double[] ALPHA = {N / 2 - 2 * N * N / 3 + 5 * N * N * N / 16, 13 * N * N / 48 - 3 * N * N * N / 5, 61 * N * N * N / 240};

    private static final double[] BETA = {N / 2 - 2 * N * N / 3 + 37 * N * N * N / 96, N * N / 48 + N * N * N / 15, 17 * N * N * N / 480};

    private static final double[] DELTA = {2 * N - 2 * N * N / 3 - 2 * N * N * N, 7 * N * N / 3 - 8 * N * N * N / 5, 56 * N * N * N / 15};

    /**
     * @return {x, y} in metres
     */
    public double[] fromWgs84(double latitude, double longitude) {
        double phi = Math.toRadians(latitude);
        double lambda = Math.toRadians(longitude - this.centralMeridian);
        double c = 2 * Math.sqrt(N) / (1 + N);
        double t = Math.sinh(atanh(Math.sin(phi)) - c * atanh(c * Math.sin(phi)));
        double xi0 = Math.atan2(t, Math.cos(lambda));
        double eta0 = atanh(Math.sin(lambda) / Math.sqrt(1 + t * t));
        double xi = xi0;
        double eta = eta0;
        for (int j = 1; j <= ALPHA.length; j++) {
            xi += ALPHA[j - 1] * Math.sin(2 * j * xi0) * Math.cosh(2 * j * eta0);
            eta += ALPHA[j - 1] * Math.cos(2 * j * xi0) * Math.sinh(2 * j * eta0);
        }
        return new double[]{500_000 + SCALE * eta, (this.south ? 10_000_000 : 0) + SCALE * xi};
    }

    private static double atanh(double value) {
        return Math.log((1 + value) / (1 - value)) / 2;
    }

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
