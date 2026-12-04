package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import it.disagili.turnogiusto.support.DatabaseDisponibilitaSupport;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Prove con dati propri, ripuliti per ID; non usa le richieste inserite a mano dall'utente. */
class GestioneRichiesteDatabaseTest extends DatabaseDisponibilitaSupport {
    private final LocalDateTime inizio = LocalDateTime.of(2027, 2, 1, 0, 0);
    private final RichiestaAssenzaService service = new RichiestaAssenzaService(new it.disagili.turnogiusto.repository.RichiestaAssenzaRepository(),
            it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
    private Utente titolare;

    @BeforeEach void creaValutatore() throws SQLException {
        try (Connection c = Database.getConnection(); PreparedStatement s = c.prepareStatement("""
                INSERT INTO utente(username, password_hash, tipo) VALUES (?, 'test-non-utilizzabile', 'TITOLARE')
                """, Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, "us10-" + UUID.randomUUID());
            s.executeUpdate();
            try (ResultSet r = s.getGeneratedKeys()) {
                assertTrue(r.next());
                titolare = new Utente(r.getInt(1), "test", TipoUtente.TITOLARE, null, "Test", false);
            }
        }
    }

    @AfterEach void eliminaValutatore() throws SQLException {
        if (titolare == null) return;
        try (Connection c = Database.getConnection();
             PreparedStatement richieste = c.prepareStatement("DELETE FROM richiesta_assenza WHERE valutata_da = ?");
             PreparedStatement account = c.prepareStatement("DELETE FROM utente WHERE id = ?")) {
            richieste.setInt(1, titolare.id());
            richieste.executeUpdate();
            account.setInt(1, titolare.id());
            account.executeUpdate();
        }
    }

    private Utente io() { return new Utente(1, "test", TipoUtente.DIPENDENTE, mario, "Mario Test", false); }
    private int invia(TipoAssenza tipo) throws SQLException {
        return service.invia(io(), tipo, inizio, inizio.plusDays(1), "Prima descrizione");
    }
    private RichiestaAssenza rileggi(int id) throws SQLException {
        return service.mieRichieste(io()).stream().filter(r -> r.id() == id).findFirst().orElseThrow();
    }

    @Test void modificaDescrizioneEGiorniMantieneIdTipoEStatoESiRilegge() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        // Anche premere Salva senza cambiare i campi deve essere innocuo.
        service.modifica(io(), id, inizio, inizio.plusDays(1), "Prima descrizione");
        service.modifica(io(), id, inizio.plusDays(2), inizio.plusDays(4), "Nuova descrizione");
        var r = rileggi(id);
        assertEquals(id, r.id());
        assertEquals(TipoAssenza.FERIE, r.tipo());
        assertEquals(StatoRichiestaAssenza.IN_ATTESA, r.stato());
        assertEquals(inizio.plusDays(2), r.inizio());
        assertEquals(inizio.plusDays(4), r.fine());
        assertEquals("Nuova descrizione", r.motivo());
        assertEquals(1, service.mieRichieste(io()).size());
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(5)));
        // Il titolare approva proprio il periodo modificato.
        new ValutazioneRichiesteService().valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, "OK");
        var assenza = new AssenzaService().trovaPerDipendente(mario, inizio, inizio.plusDays(5)).getFirst();
        assertEquals(r.inizio(), assenza.inizio());
        assertEquals(r.fine(), assenza.fine());
    }

    @Test void modificaGliOrariDiUnPermessoAncheOltreMezzanotte() throws Exception {
        int id = invia(TipoAssenza.PERMESSO);
        service.modifica(io(), id, inizio.plusHours(23), inizio.plusDays(1).plusHours(2), "Notturno");
        assertEquals(inizio.plusHours(23), rileggi(id).inizio());
        assertEquals(inizio.plusDays(1).plusHours(2), rileggi(id).fine());
    }

    @Test void datiInvalidiNonCambianoLaRichiesta() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        var prima = rileggi(id);
        assertThrows(IllegalArgumentException.class, () -> service.modifica(io(), id, inizio, inizio, ""));
        assertThrows(IllegalArgumentException.class, () -> service.modifica(io(), id, null, inizio, ""));
        assertThrows(IllegalArgumentException.class, () -> service.modifica(io(), id, inizio.plusHours(1), inizio.plusDays(2), ""));
        assertThrows(IllegalArgumentException.class, () -> service.modifica(io(), id, inizio, inizio.plusDays(2), "x".repeat(1001)));
        assertEquals(prima, rileggi(id));
    }

    @Test void eliminaSoloLaPropriaRichiestaInAttesaENonLasciaAssenze() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        var altro = new Utente(2, "altro", TipoUtente.DIPENDENTE, sara, "Sara Test", true);
        assertThrows(IllegalStateException.class, () -> service.elimina(altro, id));
        assertThrows(IllegalStateException.class, () -> service.modifica(altro, id, inizio, inizio.plusDays(2), "Altrui"));
        assertEquals("Prima descrizione", rileggi(id).motivo());
        service.elimina(io(), id);
        assertTrue(service.mieRichieste(io()).isEmpty());
        assertThrows(IllegalStateException.class, () -> service.elimina(io(), id));
        assertThrows(IllegalStateException.class, () -> service.modifica(io(), id, inizio, inizio.plusDays(2), "Scomparsa"));
        assertThrows(IllegalArgumentException.class, () -> new ValutazioneRichiesteService()
                .valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, ""));
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(2)));
    }

    @Test void richiesteApprovateNonSiModificanoENonSiEliminano() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        new ValutazioneRichiesteService().valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, "Esito definitivo");
        var prima = rileggi(id);
        assertThrows(IllegalStateException.class, () -> service.modifica(io(), id, inizio.plusDays(3), inizio.plusDays(4), "Modifica"));
        assertThrows(IllegalStateException.class, () -> service.elimina(io(), id));
        assertEquals(prima, rileggi(id));
    }

    @Test void reinviaLaRifiutataInAttesaRipulendoLaVecchiaValutazione() throws Exception {
        for (TipoAssenza tipo : List.of(TipoAssenza.FERIE, TipoAssenza.PERMESSO)) {
            int id = invia(tipo);
            var valutazione = new ValutazioneRichiesteService();
            valutazione.valuta(titolare, id, StatoRichiestaAssenza.RIFIUTATA, "Periodo non disponibile");
            var altro = new Utente(2, "altro", TipoUtente.DIPENDENTE, sara, "Sara Test", true);
            assertThrows(IllegalStateException.class, () -> service.modifica(altro, id, inizio, inizio.plusDays(2), "Altrui"));
            assertThrows(IllegalStateException.class, () -> service.elimina(altro, id));
            service.modifica(io(), id, inizio.plusDays(3), inizio.plusDays(4), "Nuovo periodo");
            var nuova = rileggi(id);
            assertEquals(id, nuova.id());
            assertEquals(tipo, nuova.tipo());
            assertEquals(StatoRichiestaAssenza.IN_ATTESA, nuova.stato());
            assertEquals("", nuova.notaValutazione());
            assertEquals("Nuovo periodo", nuova.motivo());
            try (Connection c = Database.getConnection(); PreparedStatement s = c.prepareStatement(
                    "SELECT valutata_il, valutata_da FROM richiesta_assenza WHERE id = ?")) {
                s.setInt(1, id);
                try (ResultSet r = s.executeQuery()) {
                    assertTrue(r.next());
                    assertNull(r.getObject("valutata_il"));
                    assertNull(r.getObject("valutata_da"));
                }
            }
            assertTrue(new AssenzaService().trovaPerDipendente(mario, inizio, inizio.plusDays(5)).stream()
                    .noneMatch(a -> a.tipo() == tipo && a.riferimentoId() == id));
            valutazione.valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, "Nuovo periodo approvato");
            var assenza = new AssenzaService().trovaPerDipendente(mario, inizio, inizio.plusDays(5)).stream()
                    .filter(a -> a.tipo() == tipo && a.riferimentoId() == id).findFirst().orElseThrow();
            assertEquals(nuova.inizio(), assenza.inizio());
            assertEquals(nuova.fine(), assenza.fine());
        }
    }

    @Test void eliminaLaRichiestaRifiutataSenzaCreareAssenze() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        new ValutazioneRichiesteService().valuta(titolare, id, StatoRichiestaAssenza.RIFIUTATA, "No");
        service.elimina(io(), id);
        assertTrue(service.mieRichieste(io()).isEmpty());
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(1)));
    }

    @Test void approvazioneTraLetturaEScritturaBloccaLaModificaSenzaAlterareLAssenza() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        var conApprovazioneIntermedia = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
            @Override public Optional<RichiestaAssenza> trovaPerId(int richiestaId, int dipendenteId) throws SQLException {
                var letta = super.trovaPerId(richiestaId, dipendenteId);
                new ValutazioneRichiesteService().valuta(titolare, richiestaId, StatoRichiestaAssenza.APPROVATA, "OK");
                return letta; // Lo schermo/service ha ancora la copia IN_ATTESA.
            }
        }, it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
        assertThrows(IllegalStateException.class, () -> conApprovazioneIntermedia.modifica(io(), id,
                inizio.plusDays(3), inizio.plusDays(4), "Modifica tardiva"));
        assertEquals(StatoRichiestaAssenza.APPROVATA, rileggi(id).stato());
        assertEquals(inizio, rileggi(id).inizio());
        var assenza = new AssenzaService().trovaPerDipendente(mario, inizio, inizio.plusDays(5)).getFirst();
        assertEquals(inizio, assenza.inizio());
        assertEquals(inizio.plusDays(1), assenza.fine());
    }
}
