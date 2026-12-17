package fr.graynaud.minecraft.franceplugin.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class Lambert93UtilsTest {

    @Test
    void originOfTheProjection() {
        // Lambert 93 is defined so that 46.5° N, 3° E falls on (700 000, 6 600 000)
        assertArrayEquals(new double[]{700_000, 6_600_000}, Lambert93Utils.wgs84ToLambert(46.5, 3), 0.01);
        assertArrayEquals(new double[]{46.5, 3}, Lambert93Utils.lambertToWgs84(700_000, 6_600_000), 1e-9);
    }

    @Test
    void roundTrip() {
        double[][] places = {{48.853, 2.3499}, {45.8326, 6.8652}, {43.2965, 5.3698}, {42.9371, 0.1426}, {51.0710, 2.5246}};
        for (double[] place : places) {
            double[] lambert = Lambert93Utils.wgs84ToLambert(place[0], place[1]);
            assertArrayEquals(place, Lambert93Utils.lambertToWgs84(lambert[0], lambert[1]), 1e-8);
        }
    }

    @Test
    void blocksAreCentredOnTheOrigin() {
        assertEquals(700_000, Lambert93Utils.blockToLambertX(0));
        assertEquals(6_600_000, Lambert93Utils.blockToLambertZ(0));
        assertEquals(-12_345, Lambert93Utils.lambertToBlockX(Lambert93Utils.blockToLambertX(-12_345)));
        assertEquals(54_321, Lambert93Utils.lambertToBlockZ(Lambert93Utils.blockToLambertZ(54_321)));
    }
}
