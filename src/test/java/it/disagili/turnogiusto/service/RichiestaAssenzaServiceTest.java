package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaAssenzaRepository;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RichiestaAssenzaServiceTest {
    private final Utente io = new Utente(2, "io", TipoUtente.DIPENDENTE, 7, "Io", false);
    private final LocalDateTime inizio = LocalDateTime.of(2026, 12, 10, 0, 0);
    private final List<RichiestaAssenza> salvate = new ArrayList<>();
    private final RichiestaAssenzaService service = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
        @Override public int inserisci(RichiestaAssenza r) { salvate.add(r); return 42; }
        @Override public List<RichiestaAssenza> trovaPerDipendente(int id) {
            return salvate.stream().filter(r -> r.dipendenteId() == id).toList();
        }
    }, it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);

    @Test void inviaInAttesaConIdentitaDellaSessioneELeggeSoloLeProprie() throws Exception {
        assertEquals(42, service.invia(io, TipoAssenza.FERIE, inizio, inizio.plusDays(2), "Vacanza"));
        assertEquals(7, salvate.getFirst().dipendenteId());
        assertEquals(StatoRichiestaAssenza.IN_ATTESA, salvate.getFirst().stato());
        assertEquals(1, service.mieRichieste(io).size());
        var altro = new Utente(3, "altro", TipoUtente.DIPENDENTE, 8, "Altro", true);
        assertTrue(service.mieRichieste(altro).isEmpty());
    }

    @Test void bloccaAccessiNonConsentitiPrimaDelRepository() {
        var titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        for (Utente utente : new Utente[]{null, titolare}) {
            assertThrows(SecurityException.class, () -> service.invia(utente, TipoAssenza.FERIE,
                    inizio, inizio.plusDays(1), ""));
            assertThrows(SecurityException.class, () -> service.mieRichieste(utente));
            assertThrows(SecurityException.class, () -> service.modifica(utente, 42, inizio, inizio.plusDays(1), ""));
            assertThrows(SecurityException.class, () -> service.elimina(utente, 42));
        }
        assertTrue(salvate.isEmpty());
    }

    @Test void idNonValidoNonRaggiungeIlRepository() {
        assertThrows(IllegalArgumentException.class, () -> service.modifica(io, 0, inizio, inizio.plusDays(1), ""));
        assertThrows(IllegalArgumentException.class, () -> service.elimina(io, -1));
    }

    @Test void validaPeriodoTipoETestiPrimaDiScrivere() {
        assertThrows(IllegalArgumentException.class, () -> service.invia(io, TipoAssenza.MALATTIA, inizio, inizio.plusDays(1), ""));
        assertThrows(IllegalArgumentException.class, () -> service.invia(io, TipoAssenza.PERMESSO, inizio, inizio, ""));
        assertThrows(IllegalArgumentException.class, () -> service.invia(io, TipoAssenza.FERIE, inizio.plusHours(1), inizio.plusDays(1), ""));
        assertThrows(IllegalArgumentException.class, () -> service.invia(io, TipoAssenza.FERIE, null, inizio, ""));
        assertThrows(IllegalArgumentException.class, () -> service.invia(io, TipoAssenza.FERIE, inizio, inizio.plusDays(1), "a".repeat(1001)));
        assertTrue(salvate.isEmpty());
    }

    @Test void accettaUnPermessoOrarioAncheOltreMezzanotte() throws Exception {
        service.invia(io, TipoAssenza.PERMESSO, inizio.plusHours(23), inizio.plusDays(1).plusHours(1), "");
        assertEquals(inizio.plusDays(1).plusHours(1), salvate.getFirst().fine());
    }
}
