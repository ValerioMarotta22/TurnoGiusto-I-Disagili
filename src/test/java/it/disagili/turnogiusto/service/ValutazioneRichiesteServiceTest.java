package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ValutazioneRichiesteServiceTest {
    private final ValutazioneRichiesteService service = new ValutazioneRichiesteService(() -> {
        throw new AssertionError("Non deve aprire il database per dati o permessi non validi");
    });
    private final Utente titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);

    @Test void impedisceAlDipendenteESenzaSessioneDiConsultareOValutare() {
        var dipendente = new Utente(2, "dipendente", TipoUtente.DIPENDENTE, 1, "Dipendente", true);
        for (Utente utente : new Utente[]{null, dipendente}) {
            assertThrows(SecurityException.class, () -> service.richieste(utente));
            assertThrows(SecurityException.class, () -> service.valuta(utente, 1, StatoRichiestaAssenza.APPROVATA, ""));
        }
    }

    @Test void rifiutaEsitiNonFinaliIdInvalidiENoteTroppoLunghe() {
        assertThrows(IllegalArgumentException.class, () -> service.valuta(titolare, 1, StatoRichiestaAssenza.IN_ATTESA, ""));
        assertThrows(IllegalArgumentException.class, () -> service.valuta(titolare, 1, null, ""));
        assertThrows(IllegalArgumentException.class, () -> service.valuta(titolare, 0, StatoRichiestaAssenza.APPROVATA, ""));
        assertThrows(IllegalArgumentException.class, () -> service.valuta(titolare, 1, StatoRichiestaAssenza.RIFIUTATA, "a".repeat(1001)));
    }
}
