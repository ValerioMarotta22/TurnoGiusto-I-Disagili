package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaAssenzaRepository;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RichiestaAssenzaDateTest {
    private final Utente io = new Utente(1, "io", TipoUtente.DIPENDENTE, 7, "Io", false);
    // In Italia e gia il 4 dicembre, anche se in UTC e ancora il 3.
    private final Clock orologio = Clock.fixed(Instant.parse("2026-12-03T23:30:00Z"), ZoneId.of("Europe/Rome"));
    private final LocalDateTime oggi = LocalDate.of(2026, 12, 4).atStartOfDay();
    private final Map<Integer, RichiestaAssenza> archivio = new HashMap<>();
    private int scritture;
    private final RichiestaAssenzaService service = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
        @Override public int inserisci(RichiestaAssenza r) { scritture++; return scritture; }
        @Override public Optional<RichiestaAssenza> trovaPerId(int id, int dipendenteId) {
            return Optional.ofNullable(archivio.get(id));
        }
        @Override public boolean modificaSeNonApprovata(RichiestaAssenza r) {
            scritture++; archivio.put(r.id(), r); return true;
        }
        @Override public boolean eliminaSeNonApprovata(int id, int dipendenteId) {
            scritture++; return archivio.remove(id) != null;
        }
    }, orologio);

    @Test void ferieEPermessiNelPassatoSonoRifiutatiAncheSeFinisconoNelFuturo() {
        for (TipoAssenza tipo : List.of(TipoAssenza.FERIE, TipoAssenza.PERMESSO)) {
            var errore = assertThrows(IllegalArgumentException.class,
                    () -> service.invia(io, tipo, oggi.minusDays(1), oggi.plusDays(1), ""));
            assertTrue(errore.getMessage().contains("data passata"));
        }
        assertEquals(0, scritture);
    }

    @Test void oggiEDateFutureSonoAmmessiSecondoIlFusoDellApplicazione() throws Exception {
        for (TipoAssenza tipo : List.of(TipoAssenza.FERIE, TipoAssenza.PERMESSO)) {
            service.invia(io, tipo, oggi, oggi.plusDays(1), "Oggi");
            service.invia(io, tipo, oggi.plusDays(1), oggi.plusDays(2), "Domani");
        }
        assertEquals(4, scritture);
    }

    @Test void modificaEReinvioNelPassatoNonCambianoIDatiNeLoStato() {
        for (var stato : List.of(StatoRichiestaAssenza.IN_ATTESA, StatoRichiestaAssenza.RIFIUTATA)) {
            for (TipoAssenza tipo : List.of(TipoAssenza.FERIE, TipoAssenza.PERMESSO)) {
                var prima = new RichiestaAssenza(42, 7, "Io", tipo, oggi, oggi.plusDays(1), "Originale", stato, "Nota");
                archivio.put(42, prima);
                assertThrows(IllegalArgumentException.class,
                        () -> service.modifica(io, 42, oggi.minusDays(1), oggi.plusDays(1), "Non salvare"));
                assertEquals(prima, archivio.get(42));
            }
        }
        assertEquals(0, scritture);
    }

    @Test void unaRifiutataConVecchieDatePuoEssereSpostataNelFuturoOEliminata() throws Exception {
        var vecchia = new RichiestaAssenza(42, 7, "Io", TipoAssenza.FERIE,
                oggi.minusDays(2), oggi.minusDays(1), "Vecchia", StatoRichiestaAssenza.RIFIUTATA, "No");
        archivio.put(42, vecchia);
        service.modifica(io, 42, oggi.plusDays(1), oggi.plusDays(2), "Nuove date");
        assertEquals(StatoRichiestaAssenza.IN_ATTESA, archivio.get(42).stato());
        archivio.put(42, vecchia);
        service.elimina(io, 42);
        assertTrue(archivio.isEmpty());
    }
}
