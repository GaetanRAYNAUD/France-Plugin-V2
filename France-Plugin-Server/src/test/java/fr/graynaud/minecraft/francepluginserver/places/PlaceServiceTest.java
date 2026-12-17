package fr.graynaud.minecraft.francepluginserver.places;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The names compared by {@code /tplieu} ({@link PlaceService#normalize}): accents, case and punctuation ignored.
 */
class PlaceServiceTest {

    @Test
    void accentsCaseAndPunctuationAreIgnored() {
        assertEquals("parc national des ecrins", PlaceService.normalize("Parc National des Écrins"));
        assertEquals("lac d annecy", PlaceService.normalize("Lac d’Annecy"));
        assertEquals("puy de dome", PlaceService.normalize("  Puy-de-Dôme "));
        assertEquals("ile aux cedres", PlaceService.normalize("Île aux Cèdres"));
    }
}
