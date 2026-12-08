package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Controlla il dato che rappresenta la scelta del titolare.
 * Questi test lavorano in memoria: contratto, disponibilita e presenza
 * nel servizio saranno verificati dai test del service, non dal record.
 */
class AssegnazioneCaposalaTest {
    private static final LocalDate DOMENICA = LocalDate.of(2026, 12, 6);

    @Test
    void ilCostruttoreEsistenteRappresentaUnaSceltaConfermata() {
        var scelta = new AssegnazioneCaposala(DOMENICA, Servizio.CENA, 5);
        assertTrue(scelta.confermato());
        assertEquals(new AssegnazioneCaposala(DOMENICA, Servizio.CENA, 5, true), scelta);
    }

    @Test
    void distingueLaPropostaDallaConfermaSenzaCambiarePersonaOServizio() {
        var proposta = new AssegnazioneCaposala(DOMENICA, Servizio.CENA, 5, false);
        var conferma = new AssegnazioneCaposala(proposta.giorno(), proposta.servizio(),
                proposta.dipendenteId(), true);
        // Il record e immutabile: la conferma non modifica l'oggetto proposto.
        assertFalse(proposta.confermato());
        assertTrue(conferma.confermato());
        assertNotEquals(proposta, conferma);
        assertEquals(proposta.giorno(), conferma.giorno());
        assertEquals(proposta.servizio(), conferma.servizio());
        assertEquals(proposta.dipendenteId(), conferma.dipendenteId());
    }

    @Test
    void ancheUnaPropostaDeveAvereDatiValidi() {
        assertThrows(NullPointerException.class,
                () -> new AssegnazioneCaposala(null, Servizio.CENA, 5, false));
        assertThrows(NullPointerException.class,
                () -> new AssegnazioneCaposala(DOMENICA, null, 5, false));
        assertThrows(IllegalArgumentException.class,
                () -> new AssegnazioneCaposala(DOMENICA, Servizio.CENA, 0, false));
    }

    @Test
    void conservaDipendenteEServizioNelGiornoDellaCena() {
        // La cena resta della domenica anche se termina dopo mezzanotte.
        var incarico = new AssegnazioneCaposala(DOMENICA, Servizio.CENA, 5);

        assertAll(
                () -> assertEquals(DOMENICA, incarico.giorno()),
                () -> assertEquals(Servizio.CENA, incarico.servizio()),
                () -> assertEquals(5, incarico.dipendenteId())
        );
    }

    @Test
    void rifiutaIlGiornoMancante() {
        assertThrows(NullPointerException.class,
                () -> new AssegnazioneCaposala(null, Servizio.PRANZO, 5));
    }

    @Test
    void rifiutaIlServizioMancante() {
        assertThrows(NullPointerException.class,
                () -> new AssegnazioneCaposala(DOMENICA, null, 5));
    }

    @Test
    void rifiutaUnDipendenteNonRegistrato() {
        // Nel progetto gli identificativi dei dipendenti registrati sono positivi.
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssegnazioneCaposala(DOMENICA, Servizio.PRANZO, 0)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new AssegnazioneCaposala(DOMENICA, Servizio.PRANZO, -1))
        );
    }
}
