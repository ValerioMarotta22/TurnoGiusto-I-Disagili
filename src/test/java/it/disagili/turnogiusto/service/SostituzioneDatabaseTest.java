package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.Database;
import it.disagili.turnogiusto.repository.PianoRepository;
import it.disagili.turnogiusto.repository.SostituzioneRepository;
import it.disagili.turnogiusto.support.DatabaseDisponibilitaSupport;
import org.junit.jupiter.api.*;

import java.sql.*;
import java.time.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Piano riservato con INSERT, mai con la sostituzione di un piano preesistente. */
class SostituzioneDatabaseTest extends DatabaseDisponibilitaSupport {
    // Settimana precedente al seed e orologio fissato per poter testare il blocco dei turni iniziati.
    private final LocalDate lunedi = LocalDate.of(2001, 1, 1);
    private final Clock clock = Clock.fixed(lunedi.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    private final SostituzioneService service = new SostituzioneService(Database::getConnection,
            new SostituzioneRepository(), clock);
    private int piano;
    private Utente titolare;

    @BeforeEach void preparaPiano() throws SQLException {
        piano = inserisci("INSERT INTO piano(inizio_settimana) VALUES (?)", lunedi);
        int account = inserisci("INSERT INTO utente(username, password_hash, tipo) VALUES (?, 'test', 'TITOLARE')",
                "us13-" + UUID.randomUUID());
        titolare = new Utente(account, "test", TipoUtente.TITOLARE, null, "Titolare", false);
        aggiungiContratto(mario, "FULL_TIME", lunedi, lunedi.plusDays(6));
        aggiungiContratto(giulia, "FULL_TIME", lunedi, lunedi.plusDays(6));
        cena(mario, 6);
        esegui("INSERT INTO piano_festivo VALUES (" + piano + ", '2001-01-07')");
        esegui("INSERT INTO assegnazione_caposala VALUES (" + piano + ", '2001-01-07', 'CENA', " + mario + ", 1)");
        assenzaNotturna(mario);
    }

    private void assenzaNotturna(int id) throws SQLException {
        esegui("INSERT INTO assenza(dipendente_id,inizio,fine,tipo,riferimento_id) VALUES (" + id
                + ",'2001-01-08 00:15','2001-01-08 00:45','PERMESSO'," + (1500000000L + id) + ")");
    }

    private void cena(int id, int giorno) throws SQLException {
        LocalDateTime inizio = lunedi.plusDays(giorno).atTime(18, 0);
        int turno = inserisci("""
                INSERT INTO turno(piano_id,servizio,ruolo,inizio,fine,posti_richiesti)
                VALUES (?,'CENA','CAMERIERE',?,?,1)
                """, piano, inizio, inizio.plusMinutes(390));
        inserisci("INSERT INTO assegnazione_turno(turno_id,dipendente_id) VALUES (?,?)", turno, id);
    }

    private int inserisci(String sql, Object... valori) throws SQLException {
        try (var c = Database.getConnection(); var s = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            for (int i = 0; i < valori.length; i++) s.setObject(i + 1, valori[i]);
            s.executeUpdate();
            try (var r = s.getGeneratedKeys()) {
                assertTrue(r.next());
                return r.getInt(1);
            }
        }
    }

    @AfterEach void rimuoviSoloDatiDiProva() throws SQLException {
        if (piano != 0) esegui("DELETE FROM piano WHERE id = " + piano);
        if (titolare != null) {
            esegui("DELETE FROM sostituzione_turno WHERE autorizzata_da = " + titolare.id());
            esegui("DELETE FROM utente WHERE id = " + titolare.id());
        }
    }

    private PropostaSostituzione proposta() throws SQLException {
        var posto = service.elenco(titolare, lunedi).getFirst();
        assertTrue(posto.assente());
        assertTrue(posto.caposala());
        var proposta = service.cerca(titolare, posto).orElseThrow();
        assertEquals(giulia, proposta.sostitutoId());
        return proposta;
    }

    private void verificaRegistro(Integer minuti) throws SQLException {
        try (var c = Database.getConnection(); var s = c.prepareStatement("""
                SELECT sostituito_id, sostituto_id, minuti_straordinario, inizio, fine
                FROM sostituzione_turno WHERE autorizzata_da = ?
                """)) {
            s.setInt(1, titolare.id());
            try (var r = s.executeQuery()) {
                if (minuti == null) {
                    assertFalse(r.next());
                    return;
                }
                assertTrue(r.next());
                assertEquals(mario, r.getInt(1));
                assertEquals(giulia, r.getInt(2));
                assertEquals(minuti.intValue(), r.getInt(3));
                assertEquals(lunedi.plusDays(6).atTime(18, 0), r.getObject(4, LocalDateTime.class));
                assertEquals(lunedi.plusDays(7).atTime(0, 30), r.getObject(5, LocalDateTime.class));
                assertFalse(r.next());
            }
        }
    }

    @Test void ordinariaAggiornaIMieiTurniConservaFestiviEIncaricoENonAccettaDoppioInvio() throws Exception {
        var scelta = proposta();
        verificaRegistro(null);
        service.conferma(titolare, scelta, false);
        var miei = new MieiTurniService();
        assertTrue(miei.turniDi(mario, lunedi).turni().isEmpty());
        assertEquals(Duration.ofMinutes(390), miei.turniDi(giulia, lunedi).durata());
        var piani = new PianoRepository();
        assertEquals(Set.of(lunedi.plusDays(6)), piani.trovaFestivi(lunedi));
        assertEquals(mario, piani.trova(lunedi).orElseThrow().caposala().getFirst().dipendenteId());
        assertEquals(scelta.posto().assegnazioneId(), service.elenco(titolare, lunedi).getFirst().assegnazioneId());
        assertThrows(IllegalStateException.class, () -> service.conferma(titolare, scelta, false));
        verificaRegistro(0);
    }

    @Test void emergenzaSalvaSoloSeiOreExtraDopoAutorizzazione() throws Exception {
        for (int giorno : List.of(0, 2, 4)) cena(giulia, giorno);
        var scelta = proposta();
        assertEquals(360, scelta.minutiStraordinario());
        assertThrows(IllegalStateException.class, () -> service.conferma(titolare, scelta, false));
        verificaRegistro(null);
        service.conferma(titolare, scelta, true);
        verificaRegistro(360);
        assertEquals(Duration.ofHours(26), new MieiTurniService().turniDi(giulia, lunedi).durata());
    }

    @Test void nuovaAssenzaNellaCodaNotturnaInvalidaAncheUnaPropostaGiaVisualizzata() throws Exception {
        var scelta = proposta();
        assenzaNotturna(giulia);
        assertTrue(service.cerca(titolare, scelta.posto()).isEmpty());
        assertThrows(IllegalStateException.class, () -> service.conferma(titolare, scelta, true));
        assertEquals(mario, service.elenco(titolare, lunedi).getFirst().dipendenteId());
        verificaRegistro(null);
    }

    @Test void ilCambioDiOreRichiedeUnaNuovaAnteprimaAncheConIlConsenso() throws Exception {
        var scelta = proposta();
        for (int giorno : List.of(0, 2, 4)) cena(giulia, giorno);
        assertThrows(IllegalStateException.class, () -> service.conferma(titolare, scelta, true));
        verificaRegistro(null);
    }

    @Test void turnoIniziatoNelFrattempoNonVieneRiscritto() throws Exception {
        var scelta = proposta();
        var tardi = new SostituzioneService(Database::getConnection, new SostituzioneRepository(),
                Clock.fixed(scelta.posto().inizio().toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
        assertTrue(tardi.elenco(titolare, lunedi).isEmpty());
        assertThrows(IllegalStateException.class, () -> tardi.conferma(titolare, scelta, false));
        verificaRegistro(null);
    }

    @Test void guastoDopoLaRegistrazioneAnnullaEntrambeLeScritture() throws Exception {
        var scelta = proposta();
        var guasto = new SostituzioneService(Database::getConnection, new SostituzioneRepository() {
            @Override public void registra(Connection c, PropostaSostituzione p, int id) throws SQLException {
                super.registra(c, p, id);
                throw new SQLException("Guasto prima del commit");
            }
        }, clock);
        assertThrows(SQLException.class, () -> guasto.conferma(titolare, scelta, false));
        assertEquals(scelta, proposta());
        verificaRegistro(null);
    }

    @Test void dueConfermeContemporaneeProduconoUnaSolaOperazione() throws Exception {
        var scelta = proposta();
        var via = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> conferma = () -> {
                via.await();
                try { service.conferma(titolare, scelta, false); return true; }
                catch (IllegalStateException giaEseguita) { return false; }
            };
            var prima = pool.submit(conferma);
            var seconda = pool.submit(conferma);
            via.countDown();
            assertNotEquals(prima.get(15, TimeUnit.SECONDS), seconda.get(15, TimeUnit.SECONDS));
        }
        verificaRegistro(0);
    }
}
