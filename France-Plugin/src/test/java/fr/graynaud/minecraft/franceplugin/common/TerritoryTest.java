package fr.graynaud.minecraft.franceplugin.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TerritoryTest {

    /**
     * Addresses of the IGN geocoder, which gives both their GPS coordinates and their coordinates in the legal projection
     * of the place: latitude, longitude, x, y.
     */
    private static void known(Territory territory, double latitude, double longitude, double x, double y) {
        assertEquals(territory, Territory.atGps(latitude, longitude));
        int[] block = territory.toBlock(latitude, longitude);
        assertEquals(territory, Territory.at(block[0], block[1]));
        assertEquals(x, territory.toProjectedX(block[0]), 0.51); // the nearest block
        assertEquals(y, territory.toProjectedY(block[1]), 0.51);
        // A block is a metre, about a hundred-thousandth of a degree
        assertArrayEquals(new double[]{latitude, longitude}, territory.toGps(block[0], block[1]), 1e-5);
    }

    @Test
    void knownPoints() {
        known(Territory.FXX, 46.5, 3, 700_000, 6_600_000);
        known(Territory.REU, -20.883284, 55.453926, 339179.13, 7689995.96);
        known(Territory.REU, -21.154004, 55.465895, 340712.23, 7660038.47);
        known(Territory.GUF, 4.925248, -52.311583, 354576.36, 544544.26);
        known(Territory.GUF, 3.643424, -54.042104, 162010.98, 403283.86);
        known(Territory.MYT, -12.797661, 45.197602, 521445.5, 8585231.82);
        known(Territory.SPM, 46.774528, -56.194971, 561459.66, 5180423.34);
        known(Territory.ANT, 16.23619, -61.537759, 656276.77, 1795619.34);
        known(Territory.ANT, 14.647821, -61.062126, 708707.93, 1620266.81);
        known(Territory.ANT, 18.087387, -63.079427, 491595.8, 1999855.55);
    }

    @Test
    void elsewhere() {
        assertNull(Territory.atGps(40.7128, -74.006)); // New York
        assertNull(Territory.atGps(-33.8688, 151.2093)); // Sydney
        assertNull(Territory.atGps(90, 0));
        assertNull(Territory.at(-900_000, 0));
    }

    @Test
    void metropolitanFranceHasNotMoved() {
        assertEquals(700_000, Territory.FXX.toProjectedX(0));
        assertEquals(6_600_000, Territory.FXX.toProjectedY(0));
        assertEquals(-12_345, Territory.FXX.toBlockX(Territory.FXX.toProjectedX(-12_345)));
        assertEquals(54_321, Territory.FXX.toBlockZ(Territory.FXX.toProjectedY(54_321)));
        assertEquals(Territory.FXX, Territory.at(-600_000, -500_000));
        assertEquals(Territory.FXX, Territory.at(549_999, 599_999));
    }

    @Test
    void tilesStayInsideTheirTerritory() {
        // The outermost tiles asked for before the territories existed, and their neighbours outside
        assertEquals(Territory.FXX, Territory.ofTile(-585 * 1024, -488 * 1024, 1024));
        assertEquals(Territory.FXX, Territory.ofTile(536 * 1024, 584 * 1024, 1024));
        assertNull(Territory.ofTile(-586 * 1024, 0, 1024));
        assertNull(Territory.ofTile(537 * 1024, 0, 1024));
        assertNull(Territory.ofTile(0, -489 * 1024, 1024));
        assertNull(Territory.ofTile(0, 585 * 1024, 1024));
        assertEquals(Territory.REU, Territory.ofTile(1_499_136, 1_199_104, 1024));
        assertEquals(Territory.ANT, Territory.ofTile(-1_500_160, 299_008, 1024));
        assertEquals(Territory.MYT, Territory.ofTile(1_499_136, 599_040, 1024));
        assertEquals(Territory.SPM, Territory.ofTile(-1_500_160, -300_032, 1024));
        assertEquals(Territory.GUF, Territory.ofTile(-1_500_160, 1_199_104, 1024));
    }
}
