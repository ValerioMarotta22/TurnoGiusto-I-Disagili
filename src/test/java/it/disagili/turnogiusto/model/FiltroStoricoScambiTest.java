package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** US16. Verifica i criteri di ricerca in memoria, senza JavaFX o MySQL. */
class FiltroStoricoScambiTest {
    private static final LocalDate GIORNO = LocalDate.of(2026, 12, 31);

    @Test
    void senzaFiltriNonImponeNessunCriterio() {
        var filtro = FiltroStoricoScambi.senzaFiltri();
        assertNull(filtro.dipendenteId());
        assertNull(filtro.dataInizio());
        assertNull(filtro.dataFine());
        assertNull(filtro.servizio());
        assertNull(filtro.stato());
        assertNull(filtro.responsabileId());
        assertNull(filtro.coinvolgeCaposala());
    }

    @Test
    void conservaIValoriDiUnaRicercaCombinata() {
        var filtro = new FiltroStoricoScambi(5, GIORNO, GIORNO.plusDays(2),
                Servizio.CENA, StatoScambio.APPROVATO, 42, true);
        assertEquals(5, filtro.dipendenteId());
        assertEquals(GIORNO, filtro.dataInizio());
        assertEquals(GIORNO.plusDays(2), filtro.dataFine());
        assertEquals(Servizio.CENA, filtro.servizio());
        assertEquals(StatoScambio.APPROVATO, filtro.stato());
        assertEquals(42, filtro.responsabileId());
        assertEquals(Boolean.TRUE, filtro.coinvolgeCaposala());
    }

    @Test
    void soloScambiOrdinariEDiversoDaTuttiGliScambi() {
        var ordinari = new FiltroStoricoScambi(null, null, null, null, null, null, false);
        assertEquals(Boolean.FALSE, ordinari.coinvolgeCaposala());
        assertNotEquals(FiltroStoricoScambi.senzaFiltri(), ordinari);
    }

    @Test
    void accettaUnSoloGiornoOppureUnSoloEstremo() {
        assertDoesNotThrow(() -> periodo(GIORNO, GIORNO));
        assertDoesNotThrow(() -> periodo(GIORNO, null));
        assertDoesNotThrow(() -> periodo(null, GIORNO));
    }

    @Test
    void rifiutaUnPeriodoInvertito() {
        assertThrows(IllegalArgumentException.class, () -> periodo(GIORNO, GIORNO.minusDays(1)));
    }

    @Test
    void rifiutaIdentificativiPariAZeroONegativi() {
        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new FiltroStoricoScambi(id, null, null, null, null, null, null));
            assertThrows(IllegalArgumentException.class,
                    () -> new FiltroStoricoScambi(null, null, null, null, null, id, null));
        }
    }

    private FiltroStoricoScambi periodo(LocalDate dal, LocalDate al) {
        return new FiltroStoricoScambi(null, dal, al, null, null, null, null);
    }
}
