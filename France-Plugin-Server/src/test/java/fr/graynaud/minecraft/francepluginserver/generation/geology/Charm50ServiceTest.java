package fr.graynaud.minecraft.francepluginserver.generation.geology;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Lithology codes given to 1:50,000 legends by {@link Charm50Service#classify}: the first keyword found wins.
 */
class Charm50ServiceTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Granite porphyroïde à biotite               | 8
            Monzogranite à grain moyen                  | 8
            Gneiss œillés                               | 10
            Micaschistes à deux micas                   | 11
            Schistes ardoisiers                         | 12
            Basalte des plateaux                        | 7
            Serpentinites                               | 9
            Craie blanche à silex                       | 3
            Calcaires oolithiques                       | 2
            Grès vosgien                                | 5
            Alluvions récentes : limons, sables, galets | 6
            Argiles à silex                             | 1
            Remblais                                    | 0
            Réseau hydrographique                       | 0
            """)
    void classifiesByKeyword(String description, int code) {
        assertEquals(code, Charm50Service.classify(description));
    }
}
