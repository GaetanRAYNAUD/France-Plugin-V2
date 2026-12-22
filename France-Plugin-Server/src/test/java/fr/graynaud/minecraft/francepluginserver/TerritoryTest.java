package fr.graynaud.minecraft.francepluginserver;

import mil.nga.geopackage.BoundingBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Projection and extent of each territory. The points are addresses of the IGN geocoder, which gives both their GPS
 * coordinates and their coordinates in the legal projection of the place.
 */
class TerritoryTest {

    @Test
    void oneElevationLayerPerIsland() {
        assertTrue(Territory.ANT.elevationLayer(new BoundingBox(700_000, 1_620_000, 701_024, 1_621_024)).contains("MTQ"));
        assertTrue(Territory.ANT.elevationLayer(new BoundingBox(655_000, 1_795_000, 656_024, 1_796_024)).contains("GLP"));
    }

    @ParameterizedTest
    @CsvSource(textBlock = """
            FXX, 46.5,       3,          700000,    6600000
            REU, -20.883284, 55.453926,  339179.13, 7689995.96
            REU, -21.154004, 55.465895,  340712.23, 7660038.47
            GUF, 4.925248,   -52.311583, 354576.36, 544544.26
            GUF, 3.643424,   -54.042104, 162010.98, 403283.86
            MYT, -12.797661, 45.197602,  521445.5,  8585231.82
            SPM, 46.774528,  -56.194971, 561459.66, 5180423.34
            ANT, 16.23619,   -61.537759, 656276.77, 1795619.34
            ANT, 14.647821,  -61.062126, 708707.93, 1620266.81
            ANT, 18.087387,  -63.079427, 491595.8,  1999855.55
            """)
    void knownPoints(Territory territory, double latitude, double longitude, double x, double y) {
        assertArrayEquals(new double[]{latitude, longitude}, territory.projection().toWgs84(x, y), 2e-7);
        assertTrue(territory.bounds().contains(new BoundingBox(x, y, x + 1, y + 1)));
    }

    @Test
    void codes() {
        assertEquals(Optional.of(Territory.REU), Territory.of("REU"));
        assertEquals(Optional.empty(), Territory.of("../REU"));
    }
}
