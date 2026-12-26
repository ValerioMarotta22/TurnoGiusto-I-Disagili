package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** US12: esempi in memoria, senza JavaFX o database. */
class RiferimentoTurnoTest {
    private static final LocalDateTime INIZIO = LocalDateTime.of(2026, 12, 27, 18, 0);
    private static final LocalDateTime FINE = LocalDateTime.of(2026, 12, 28, 0, 30);
    private final RiferimentoTurno cena = new RiferimentoTurno(
            Servizio.CENA, Ruolo.CAMERIERE, INIZIO, FINE);

    @Test
    void cenaDomenicaleConservaLaFineDelLunedi() {
        var turno = new Turno(Servizio.CENA, Ruolo.CAMERIERE, INIZIO, FINE, 1, List.of());
        assertEquals(cena, RiferimentoTurno.daTurno(turno));
        assertTrue(cena.corrispondeA(turno));
    }

    @Test
    void riconosceLaRigaAncheSeCambiaIlDipendente() {
        // Il service dovrà controllare separatamente chi occupa il posto al momento della decisione.
        var prima = new Turno(Servizio.CENA, Ruolo.CAMERIERE, INIZIO, FINE, 1,
                List.of(new AssegnazioneTurno(5, INIZIO, FINE)));
        var dopo = new Turno(Servizio.CENA, Ruolo.CAMERIERE, INIZIO, FINE, 1,
                List.of(new AssegnazioneTurno(8, INIZIO, FINE)));
        assertTrue(RiferimentoTurno.daTurno(prima).corrispondeA(dopo));
    }

    @Test
    void distingueRuoloServizioEOrariAncheConUnSoloMinutoDiDifferenza() {
        assertFalse(cena.corrispondeA(new Turno(Servizio.CENA, Ruolo.CUOCO, INIZIO, FINE, 1, List.of())));
        assertFalse(cena.corrispondeA(new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, INIZIO, FINE, 1, List.of())));
        assertFalse(cena.corrispondeA(new Turno(Servizio.CENA, Ruolo.CAMERIERE, INIZIO.plusMinutes(1), FINE, 1, List.of())));
        assertFalse(cena.corrispondeA(new Turno(Servizio.CENA, Ruolo.CAMERIERE, INIZIO, FINE.minusMinutes(1), 1, List.of())));
    }

    @Test
    void rifiutaDurataNullaONegativa() {
        for (var fine : List.of(INIZIO, INIZIO.minusMinutes(1))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE, INIZIO, fine));
        }
    }

    @Test
    void turnoMancanteNonCorrispondeENonPuoGenerareUnRiferimento() {
        assertFalse(cena.corrispondeA(null));
        assertThrows(NullPointerException.class, () -> RiferimentoTurno.daTurno(null));
    }
}
