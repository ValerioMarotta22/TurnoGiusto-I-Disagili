package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Primo passo di US23: verifica solo i dati dell'accesso, tutto in memoria.
 * Non apre JavaFX e non legge il database. Il codice qui e un esempio:
 * generazione, unicita e autorizzazione saranno responsabilita del service.
 */
class AccessoServizioCaposalaTest {
    private static final LocalDate DOMENICA = LocalDate.of(2026, 12, 6);

    @Test
    void conservaIlCollegamentoAlServizioAnchePerUnaCenaPassata() {
        // Nessuna scadenza legata all'orologio: il giorno identifica il servizio.
        var accesso = new AccessoServizioCaposala("ABC123", 5, DOMENICA, Servizio.CENA);
        assertAll(
                () -> assertEquals("ABC123", accesso.codice()),
                () -> assertEquals(5, accesso.dipendenteId()),
                () -> assertEquals(DOMENICA, accesso.giorno()),
                () -> assertEquals(Servizio.CENA, accesso.servizio())
        );
    }

    @Test
    void eliminaSoloGliSpaziEsterniAlCodice() {
        // Un incolla con spazi esterni non deve creare un codice differente.
        var accesso = new AccessoServizioCaposala("  AbC123\t", 5, DOMENICA, Servizio.PRANZO);
        assertEquals("AbC123", accesso.codice());
    }

    @Test
    void rifiutaUnCodiceAssenteOVuoto() {
        for (String codice : new String[]{null, "", "  ", "\t\n"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new AccessoServizioCaposala(codice, 5, DOMENICA, Servizio.CENA));
        }
    }

    @Test
    void rifiutaIdentificativiNonPositivi() {
        // Gli ID dei dipendenti registrati sono positivi; l'esistenza si verifica nel service.
        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new AccessoServizioCaposala("ABC123", id, DOMENICA, Servizio.CENA));
        }
    }

    @Test
    void richiedeIlGiornoDelServizio() {
        assertThrows(NullPointerException.class,
                () -> new AccessoServizioCaposala("ABC123", 5, null, Servizio.CENA));
    }

    @Test
    void richiedeIlTipoDiServizio() {
        assertThrows(NullPointerException.class,
                () -> new AccessoServizioCaposala("ABC123", 5, DOMENICA, null));
    }
}
