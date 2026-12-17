package fr.graynaud.minecraft.francepluginserver.generation.sea;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The squeezing of the sea depth into the 64 blocks below sea level ({@link SeaService#blocks}).
 */
class SeaServiceTest {

    @Test
    void shallowSeaKeepsItsDepth() {
        assertEquals(1, SeaService.blocks(0));
        assertEquals(1, SeaService.blocks(-3)); // a shore above 0 m still gets one block of water
        assertEquals(7, SeaService.blocks(7.2));
        assertEquals(20, SeaService.blocks(SeaService.REAL_DEPTH));
    }

    @Test
    void deepSeaIsSqueezed() {
        assertEquals(37, SeaService.blocks(100));
        assertEquals(48, SeaService.blocks(200));
        assertEquals(SeaService.MAX_BLOCKS, SeaService.blocks(2500));

        int previous = 0;
        for (int depth = 0; depth <= 3000; depth += 5) {
            int blocks = SeaService.blocks(depth);
            assertTrue(blocks >= previous, "deeper sea, deeper bed: " + depth + " m");
            previous = blocks;
        }
    }
}
