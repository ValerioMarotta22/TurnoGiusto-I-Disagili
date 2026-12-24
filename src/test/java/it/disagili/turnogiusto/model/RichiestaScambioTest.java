package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static it.disagili.turnogiusto.model.StatoScambio.*;
import static org.junit.jupiter.api.Assertions.*;

/** Regole del modello in memoria. Il piano e le autorizzazioni saranno verificati dal service. */
class RichiestaScambioTest {
    private static final LocalDateTime INVIO = LocalDateTime.of(2026, 12, 24, 9, 0);
    private static final LocalDateTime DECISIONE = INVIO.plusHours(1);
    private static final RiferimentoTurno PRANZO = new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE,
            INVIO.plusDays(1).withHour(11).withMinute(30), INVIO.plusDays(1).withHour(16));
    private static final RiferimentoTurno CENA = new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE,
            INVIO.plusDays(2).withHour(18), INVIO.plusDays(3).withHour(0).withMinute(30));

    // I due dipendenti restano gli stessi. Ogni prova cambia solo i dati della decisione.
    private RichiestaScambio richiesta(StatoScambio stato, Integer responsabile, LocalDateTime data, String motivo) {
        return new RichiestaScambio(1, 5, 8, PRANZO, CENA, stato, INVIO,
                "  Impegno personale  ", responsabile, data, motivo);
    }

    @Test void unaRichiestaAttivaImpegnaSoloLeDueCoppieDipendenteTurno() {
        for (var stato : List.of(IN_ATTESA_COLLEGA, IN_ATTESA_CAPOSALA, IN_ATTESA_TITOLARE)) {
            var r = richiesta(stato, null, null, null);
            assertTrue(r.coinvolgeAssegnazione(5, PRANZO));
            assertTrue(r.coinvolgeAssegnazione(8, CENA));
            // Lo stesso dipendente può proporre un altro turno e un collega può lavorare nello stesso servizio.
            assertFalse(r.coinvolgeAssegnazione(5, CENA));
            assertFalse(r.coinvolgeAssegnazione(8, PRANZO));
            assertFalse(r.coinvolgeAssegnazione(9, PRANZO));
        }
    }

    @Test void loStoricoNonBloccaNuoveProposte() {
        for (var r : List.of(richiesta(RIFIUTATO_COLLEGA, null, null, null),
                richiesta(ANNULLATO, null, null, null), richiesta(SCADUTO, null, null, null),
                richiesta(RIFIUTATO, 42, DECISIONE, "Copertura insufficiente"),
                richiesta(APPROVATO, 42, DECISIONE, null))) {
            assertFalse(r.coinvolgeAssegnazione(5, PRANZO));
            assertFalse(r.coinvolgeAssegnazione(8, CENA));
        }
    }

    @Test void propostaNuovaNonRichiedeIdENonEAncoraValutabile() {
        var r = new RichiestaScambio(null, 5, 8, PRANZO, CENA, IN_ATTESA_COLLEGA, INVIO,
                null, null, null, null);
        assertTrue(r.attiva());
        assertFalse(r.daValutareCaposala());
        assertFalse(r.daValutareTitolare());
    }

    @Test void distingueLeDueCodeDiValutazione() {
        var caposala = richiesta(IN_ATTESA_CAPOSALA, null, null, null);
        var titolare = richiesta(IN_ATTESA_TITOLARE, null, null, null);
        assertTrue(caposala.attiva() && titolare.attiva());
        assertTrue(caposala.daValutareCaposala());
        assertFalse(caposala.daValutareTitolare());
        assertTrue(titolare.daValutareTitolare());
        assertFalse(titolare.daValutareCaposala());
    }

    @Test void rifiutoDelCollegaScadenzaEAnnullamentoChiudonoLaRichiesta() {
        for (var stato : List.of(RIFIUTATO_COLLEGA, SCADUTO, ANNULLATO)) {
            var r = richiesta(stato, null, null, null);
            assertFalse(r.attiva());
            assertFalse(r.approvata());
        }
    }

    @Test void approvazioneConservaAutoreEOraPerLoStorico() {
        var r = richiesta(APPROVATO, 42, DECISIONE, null);
        assertTrue(r.approvata());
        assertFalse(r.attiva());
        assertEquals(42, r.responsabileId());
        assertEquals(DECISIONE, r.dataDecisione());
    }

    @Test void rifiutoConservaLeDueMotivazioniDistinte() {
        var r = richiesta(RIFIUTATO, 42, DECISIONE, "  Copertura insufficiente  ");
        assertFalse(r.attiva());
        assertFalse(r.approvata());
        assertEquals("Impegno personale", r.motivazione());
        assertEquals("Copertura insufficiente", r.motivazioneRifiuto());
    }

    @Test void rifiutoDelResponsabileRichiedeUnMotivo() {
        for (String motivo : new String[]{null, "", "   "}) {
            assertThrows(IllegalArgumentException.class, () -> richiesta(RIFIUTATO, 42, DECISIONE, motivo));
        }
    }

    @Test void decisioneRichiedeResponsabileValidoEDataNonPrecedenteAllInvio() {
        for (var stato : List.of(APPROVATO, RIFIUTATO)) {
            String motivo = stato == RIFIUTATO ? "Copertura" : null;
            assertThrows(IllegalArgumentException.class, () -> richiesta(stato, null, DECISIONE, motivo));
            assertThrows(IllegalArgumentException.class, () -> richiesta(stato, 0, DECISIONE, motivo));
            assertThrows(IllegalArgumentException.class, () -> richiesta(stato, 42, null, motivo));
            assertThrows(IllegalArgumentException.class, () -> richiesta(stato, 42, INVIO.minusSeconds(1), motivo));
        }
    }

    @Test void impedisceScambiConSeStessiOTraTurniIdentici() {
        assertThrows(IllegalArgumentException.class, () -> new RichiestaScambio(null, 5, 5,
                PRANZO, CENA, IN_ATTESA_COLLEGA, INVIO, null, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new RichiestaScambio(null, 5, 8,
                PRANZO, PRANZO, IN_ATTESA_COLLEGA, INVIO, null, null, null, null));
    }
}
