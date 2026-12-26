package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import it.disagili.turnogiusto.support.DatabaseDisponibilitaSupport;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

/** Prove reali di commit, rollback, concorrenza e collegamento US10 -> US11 -> generatore. */
class ValutazioneRichiesteDatabaseTest extends DatabaseDisponibilitaSupport {
    private final LocalDateTime inizio = LocalDateTime.of(2027, 1, 11, 0, 0);
    private Utente titolare;
    private final RichiestaAssenzaService invio = new RichiestaAssenzaService(new it.disagili.turnogiusto.repository.RichiestaAssenzaRepository(),
            it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
    private final ValutazioneRichiesteService valutazione = new ValutazioneRichiesteService();

    @BeforeEach void creaTitolare() throws SQLException {
        try (Connection c = Database.getConnection(); PreparedStatement s = c.prepareStatement("""
                INSERT INTO utente(username, password_hash, tipo) VALUES (?, 'test-non-utilizzabile', 'TITOLARE')
                """, Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, "us11-" + UUID.randomUUID());
            s.executeUpdate();
            try (ResultSet r = s.getGeneratedKeys()) {
                assertTrue(r.next());
                titolare = new Utente(r.getInt(1), "test", TipoUtente.TITOLARE, null, "Test", false);
            }
        }
    }

    @AfterEach void eliminaTitolare() throws SQLException {
        if (titolare == null) return;
        // Rimuove esclusivamente le righe create da questo test; il support pulisce le anagrafiche.
        try (Connection c = Database.getConnection();
             PreparedStatement richieste = c.prepareStatement("DELETE FROM richiesta_assenza WHERE valutata_da = ?");
             PreparedStatement utente = c.prepareStatement("DELETE FROM utente WHERE id = ?")) {
            richieste.setInt(1, titolare.id());
            richieste.executeUpdate();
            utente.setInt(1, titolare.id());
            utente.executeUpdate();
        }
    }

    private Utente dipendente() {
        return new Utente(1, "test", TipoUtente.DIPENDENTE, mario, "Mario Test", false);
    }

    private int invia(TipoAssenza tipo) throws SQLException {
        return invio.invia(dipendente(), tipo, inizio, inizio.plusDays(1), "Motivo");
    }

    private RichiestaAssenza rileggi(int id) throws SQLException {
        return invio.mieRichieste(dipendente()).stream().filter(r -> r.id() == id).findFirst().orElseThrow();
    }

    @Test void approvaFerieEPermessiERendeVisibileLEsitoAlDipendente() throws Exception {
        for (TipoAssenza tipo : List.of(TipoAssenza.FERIE, TipoAssenza.PERMESSO)) {
            // Stesso dipendente, periodi distinti per poter approvare entrambe le richieste.
            var dal = tipo == TipoAssenza.FERIE ? inizio : inizio.plusDays(1);
            int id = invio.invia(dipendente(), tipo, dal, dal.plusDays(1), "Motivo");
            assertTrue(valutazione.richieste(titolare).stream().anyMatch(r -> r.id() == id));
            valutazione.valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, "Concesso");
            assertEquals(StatoRichiestaAssenza.APPROVATA, rileggi(id).stato());
            assertEquals("Concesso", rileggi(id).notaValutazione());
            var assenze = new AssenzaService().trovaPerDipendente(mario, dal, dal.plusDays(1));
            assertEquals(1, assenze.stream().filter(a -> a.tipo() == tipo && a.riferimentoId() == id).count());
            assertThrows(IllegalStateException.class,
                    () -> valutazione.valuta(titolare, id, StatoRichiestaAssenza.RIFIUTATA, "Ripetizione"));
        }
    }

    @Test void ilRifiutoNonCreaAssenzeERestaVisibile() throws Exception {
        int id = invia(TipoAssenza.PERMESSO);
        valutazione.valuta(titolare, id, StatoRichiestaAssenza.RIFIUTATA, "Periodo non disponibile");
        assertEquals(StatoRichiestaAssenza.RIFIUTATA, rileggi(id).stato());
        assertEquals("Periodo non disponibile", rileggi(id).notaValutazione());
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(1)));
    }

    @Test void nonApprovaDateModificateDopoLAperturaDellAnteprima() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        var visualizzata = rileggi(id);
        invio.modifica(dipendente(), id, inizio.plusDays(2), inizio.plusDays(3), "Nuove date");
        assertThrows(IllegalStateException.class,
                () -> valutazione.valuta(titolare, visualizzata, StatoRichiestaAssenza.APPROVATA, "OK"));
        assertEquals(StatoRichiestaAssenza.IN_ATTESA, rileggi(id).stato());
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(4)));
        valutazione.valuta(titolare, rileggi(id), StatoRichiestaAssenza.APPROVATA, "OK");
        assertFalse(new AssenzaService().disponibile(mario, inizio.plusDays(2), inizio.plusDays(3)));
    }

    @Test void annullaAncheLEsitoSeFallisceLaRegistrazioneDellAssenza() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        var guasto = new ValutazioneRichiesteService(Database::getConnection,
                new ValutazioneRichiesteRepository(), new AssenzaService(new AssenzaRepository() {
                    @Override public void inserisci(Connection c, Assenza a) throws SQLException {
                        // L'errore avviene DOPO l'inserimento, per verificare il rollback di entrambe le tabelle.
                        super.inserisci(c, a);
                        throw new SQLException("Errore simulato prima del commit");
                    }
                }));
        assertThrows(SQLException.class, () -> guasto.valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, "OK"));
        assertEquals(StatoRichiestaAssenza.IN_ATTESA, rileggi(id).stato());
        assertEquals("", rileggi(id).notaValutazione());
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(1)));
    }

    @Test void dueApprovazioniContemporaneeProduconoUnaSolaAssenza() throws Exception {
        int id = invia(TipoAssenza.FERIE);
        CountDownLatch partenza = new CountDownLatch(1);
        Callable<Boolean> approva = () -> {
            assertTrue(partenza.await(5, TimeUnit.SECONDS));
            try {
                valutazione.valuta(titolare, id, StatoRichiestaAssenza.APPROVATA, "OK");
                return true;
            } catch (IllegalStateException e) { return false; }
        };
        try (var esecutore = Executors.newFixedThreadPool(2)) {
            var prima = esecutore.submit(approva);
            var seconda = esecutore.submit(approva);
            partenza.countDown();
            assertNotEquals(prima.get(10, TimeUnit.SECONDS), seconda.get(10, TimeUnit.SECONDS));
        }
        assertEquals(1, new AssenzaService().trovaPerDipendente(mario, inizio, inizio.plusDays(1)).size());
    }

    @Test void ilGeneratoreLeggeLApprovazionePersistitaMaIgnoraAttesaERifiuto() throws Exception {
        LocalDate lunedi = inizio.toLocalDate();
        var persona = new DipendenteRepository().trovaTutti(lunedi).stream()
                .filter(d -> d.getId() == mario).findFirst().orElseThrow();
        var generatore = new GenerazioneTurniService(new FabbisognoRepository() {
            @Override public List<Fabbisogno> trovaTutti() {
                return List.of(new Fabbisogno(Ruolo.CAMERIERE, TipoGiorno.FESTIVO, Servizio.PRANZO, 1));
            }
        }, new DipendenteRepository() {
            @Override public List<Dipendente> trovaTutti(LocalDate data) { return List.of(persona); }
        }, new DisponibilitaRepository(), null);
        int id = invia(TipoAssenza.FERIE);
        assertEquals(0, generatore.generaPerRuolo(lunedi, Set.of(lunedi), List.of()).piano().postiScoperti());
        valutazione.valuta(titolare, id, StatoRichiestaAssenza.RIFIUTATA, "No");
        assertEquals(0, generatore.generaPerRuolo(lunedi, Set.of(lunedi), List.of()).piano().postiScoperti());
        int nuova = invia(TipoAssenza.FERIE);
        valutazione.valuta(titolare, nuova, StatoRichiestaAssenza.APPROVATA, "OK");
        assertEquals(1, generatore.generaPerRuolo(lunedi, Set.of(lunedi), List.of()).piano().postiScoperti());
    }
}
