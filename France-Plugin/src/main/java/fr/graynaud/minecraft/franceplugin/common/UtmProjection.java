package fr.graynaud.minecraft.franceplugin.common;

/**
 * UTM on the GRS80 ellipsoid (overseas territories), by the series of Krüger to the third order: under a millimetre in a
 * zone. The same formulas as the server's {@code Utm}. The French geodetic systems and WGS84 differ by less than a metre,
 * so the geographic coordinates can be used as GPS coordinates.
 *
 * @param centralMeridian longitude of the middle of the zone, in degrees
 * @param south           whether the zone lies in the southern hemisphere (northings counted from 10,000 km)
 */
record UtmProjection(double centralMeridian, boolean south) implements Territory.Projection {

    /**
     * Farthest longitude from the central meridian that is converted, in degrees: the series mean nothing far away.
     */
    private static final double MAX_OFFSET = 10;

    private static final double N = 1 / (2 * 298.257222101 - 1);

    private static final double SCALE = 0.9996 * 6_378_137 / (1 + N) * (1 + N * N / 4 + N * N * N * N / 64);

    private static final double[] ALPHA = {N / 2 - 2 * N * N / 3 + 5 * N * N * N / 16, 13 * N * N / 48 - 3 * N * N * N / 5, 61 * N * N * N / 240};

    private static final double[] BETA = {N / 2 - 2 * N * N / 3 + 37 * N * N * N / 96, N * N / 48 + N * N * N / 15, 17 * N * N * N / 480};

    private static final double[] DELTA = {2 * N - 2 * N * N / 3 - 2 * N * N * N, 7 * N * N / 3 - 8 * N * N * N / 5, 56 * N * N * N / 15};

    @Override
    public double[] toWgs84(double x, double y) {
        double xi = (y - falseNorthing()) / SCALE;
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

    @Override
    public double[] fromWgs84(double latitude, double longitude) {
        double offset = longitude - this.centralMeridian;
        if (Math.abs(offset) > MAX_OFFSET || Math.abs(latitude) >= 90) {
            return new double[]{Double.NaN, Double.NaN};
        }

        double sin = Math.sin(Math.toRadians(latitude));
        double e = 2 * Math.sqrt(N) / (1 + N);
        double t = Math.sinh(atanh(sin) - e * atanh(e * sin));
        double xi = Math.atan2(t, Math.cos(Math.toRadians(offset)));
        double eta = atanh(Math.sin(Math.toRadians(offset)) / Math.sqrt(1 + t * t));
        double x = eta;
        double y = xi;
        for (int j = 1; j <= ALPHA.length; j++) {
            x += ALPHA[j - 1] * Math.cos(2 * j * xi) * Math.sinh(2 * j * eta);
            y += ALPHA[j - 1] * Math.sin(2 * j * xi) * Math.cosh(2 * j * eta);
        }
        return new double[]{500_000 + SCALE * x, falseNorthing() + SCALE * y};
    }

    private double falseNorthing() {
        return this.south ? 10_000_000 : 0;
    }

    private static double atanh(double value) {
        return Math.log((1 + value) / (1 - value)) / 2;
    }
}
