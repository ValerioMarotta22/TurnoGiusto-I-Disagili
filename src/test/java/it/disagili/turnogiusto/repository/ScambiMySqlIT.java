package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Solo su richiesta esplicita con -Dtest=ScambiMySqlIT -Dus12.docker=true.
 * Crea un MySQL effimero, senza montare directory o volumi dell'applicazione.
 * Le connessioni usano esclusivamente la porta assegnata al nuovo container.
 */
@EnabledIfSystemProperty(named = "us12.docker", matches = "true")
class ScambiMySqlIT {
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final String CODICE = "A".repeat(32);
    private static final Utente TITOLARE = new Utente(1, "test", TipoUtente.TITOLARE, null, "Titolare", false);
    private static final Utente CAPO = new Utente(2, "capo", TipoUtente.DIPENDENTE, 9, "Anna", false);
    private static String container;
    private static String url;
    private final RichiestaScambioRepository repo = new RichiestaScambioRepository(ScambiMySqlIT::apri);
    private final ApprovazioneScambioService service = new ApprovazioneScambioService(new VerificaScambioService(), repo);
    private final RichiestaAssenzaRepository assenze = new RichiestaAssenzaRepository(ScambiMySqlIT::apri);
    private final RichiestaMalattiaRepository certificati = new RichiestaMalattiaRepository(ScambiMySqlIT::apri);

    private static String docker(String... parametri) throws Exception {
        var comando = new ArrayList<>(List.of("docker"));
        comando.addAll(List.of(parametri));
        var processo = new ProcessBuilder(comando).redirectError(ProcessBuilder.Redirect.INHERIT);
        processo.environment().put("MYSQL_PASSWORD", PASSWORD);
        var p = processo.start();
        if (!p.waitFor(45, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw new IllegalStateException("Docker non ha risposto.");
        }
        assertEquals(0, p.exitValue());
        return new String(p.getInputStream().readAllBytes()).strip();
    }

    private static Connection apri() throws SQLException {
        return DriverManager.getConnection(url, "prova", PASSWORD);
    }

    @BeforeAll static void avvia() throws Exception {
        container = docker("run", "--pull=never", "--rm", "-d", "--tmpfs", "/var/lib/mysql",
                "-p", "127.0.0.1::3306", "-e", "MYSQL_RANDOM_ROOT_PASSWORD=yes",
                "-e", "MYSQL_DATABASE=us12_test", "-e", "MYSQL_USER=prova", "-e", "MYSQL_PASSWORD", "mysql:8.4");
        assertTrue(container.matches("[0-9a-f]{64}"));
        String indirizzo = docker("port", container, "3306/tcp");
        assertTrue(indirizzo.matches("127[.]0[.]0[.]1:[0-9]+"));
        url = "jdbc:mysql://" + indirizzo + "/us12_test?allowPublicKeyRetrieval=true&sslMode=DISABLED&connectTimeout=2000&socketTimeout=15000";
        for (int i = 0; ; i++) {
            try (var c = apri()) { break; }
            catch (SQLException e) {
                if (i >= 60) throw e;
                Thread.sleep(1000);
            }
        }
        try (var c = apri(); var s = c.createStatement()) {
            for (String file : List.of("init/01_schema.sql", "init/06_assenze.sql", "init/07_richieste_assenza.sql", "init/11_gestione_caposala.sql",
                    "init/12_commenti_certificati.sql", "migrations/16_richieste_scambio.sql",
                    "migrations/17_incarichi_scambio.sql", "init/16_richieste_scambio.sql")) {
                var script = Files.readString(Path.of("db", file)).replaceAll("(?m)^\\s*--.*$", "");
                for (String sql : script.split(";")) if (!sql.isBlank()) s.execute(sql);
            }
            s.executeUpdate("INSERT INTO dipendente VALUES (5,'Luca','A','CAMERIERE'),(8,'Eva','B','CAMERIERE'),(9,'Anna','C','CAMERIERE')");
            s.executeUpdate("INSERT INTO utente VALUES (1,'test','x','TITOLARE',NULL),(2,'capo','x','DIPENDENTE',9)");
            s.executeUpdate("INSERT INTO contratto (dipendente_id,tipo,ore_settimanali,costo_orario,data_inizio) "
                    + "SELECT id,'FULL_TIME',40,10,'2025-01-01' FROM dipendente");
        }
    }

    @AfterAll static void termina() throws Exception {
        if (container != null && container.matches("[0-9a-f]{64}")) docker("stop", "--time", "10", container);
    }

    private VoceStoricoScambio nelloStorico(int id) throws SQLException {
        var storico = new StoricoScambiRepository(ScambiMySqlIT::apri, Clock.systemDefaultZone());
        var voci = storico.elenco().stream().filter(v -> v.richiesta().id() == id).toList();
        assertEquals(1, voci.size());
        return voci.getFirst();
    }

    @Test void storicoConservaITurniOriginaliDopoLoScambio() throws Exception {
        int id = prepara(10, true);
        var prima = nelloStorico(id);
        assertEquals(VoceStoricoScambio.Incarichi.RICHIEDENTE, prima.incarichi());
        assertEquals("Luca A", prima.richiedente());
        assertEquals("Eva B", prima.destinatario());
        service.approva(TITOLARE, service.apri(TITOLARE, id), Map.of(), true);
        var dopo = nelloStorico(id);
        assertTrue(dopo.richiesta().approvata());
        assertEquals(prima.richiesta().turnoRichiedente(), dopo.richiesta().turnoRichiedente());
        assertEquals(prima.richiesta().turnoDestinatario(), dopo.richiesta().turnoDestinatario());
        assertEquals(VoceStoricoScambio.Incarichi.RICHIEDENTE, dopo.incarichi());
        assertTrue(dopo.responsabile().contains("test"));
        assertNotNull(dopo.richiesta().dataDecisione());
    }

    @Test void storicoRiportaIlMotivoDelRifiuto() throws Exception {
        int id = prepara(11, true);
        service.rifiuta(TITOLARE, service.apri(TITOLARE, id).richiesta(), "Copertura insufficiente");
        var voce = nelloStorico(id);
        assertEquals(StatoScambio.RIFIUTATO, voce.richiesta().stato());
        assertEquals("Copertura insufficiente", voce.richiesta().motivazioneRifiuto());
        assertTrue(voce.conCaposala());
    }

    @Test void dueCaposalaRestanoRiconoscibiliAncheDopoRifiutoECambioPiano() throws Exception {
        int id = prepara(12, true, true);
        service.rifiuta(TITOLARE, service.apri(TITOLARE, id).richiesta(), "Copertura");
        try (var c = apri(); var s = c.createStatement()) {
            s.executeUpdate("UPDATE assegnazione_caposala SET confermato=FALSE WHERE piano_id=12");
            // Una seconda applicazione della migrazione deve lasciare intatti gli incarichi.
            var script = Files.readString(Path.of("db/migrations/17_incarichi_scambio.sql"));
            for (String sql : script.split(";")) if (!sql.isBlank()) s.execute(sql);
        }
        assertEquals(VoceStoricoScambio.Incarichi.ENTRAMBI, nelloStorico(id).incarichi());
    }

    // Ogni prova usa una settimana diversa. Rilegge sempre da una nuova connessione.
    private int prepara(int settimana, boolean coinvolgeCapo) throws SQLException {
        return prepara(settimana, coinvolgeCapo, false);
    }

    private int prepara(int settimana, boolean coinvolgeCapo, boolean collegaCapo) throws SQLException {
        var giorno = LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(settimana);
        var a = new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE, giorno.atTime(18, 0), giorno.plusDays(1).atTime(0, 30));
        var b = new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE, giorno.plusDays(2).atTime(11, 30), giorno.plusDays(2).atTime(16, 0));
        try (var c = apri(); var s = c.createStatement()) {
            s.executeUpdate("INSERT INTO piano VALUES (" + settimana + ",'" + giorno + "')");
            for (var t : List.of(a, b)) {
                int id = settimana * 10 + (t == a ? 1 : 2);
                s.executeUpdate("INSERT INTO turno (id,piano_id,servizio,ruolo,inizio,fine,posti_richiesti) VALUES ("
                        + id + "," + settimana + ",'" + t.servizio().name() + "','CAMERIERE','" + t.inizio() + "','" + t.fine() + "',1)");
                s.executeUpdate("INSERT INTO assegnazione_turno(turno_id,dipendente_id) VALUES (" + id + "," + (t == a ? 5 : 8) + ")");
            }
            if (!coinvolgeCapo) {
                s.executeUpdate("INSERT INTO assegnazione_turno(turno_id,dipendente_id) VALUES (" + (settimana * 10 + 1) + ",9)");
                s.executeUpdate("UPDATE turno SET posti_richiesti=2 WHERE id=" + (settimana * 10 + 1));
                s.executeUpdate("INSERT INTO codice_servizio_caposala VALUES ('" + CODICE + "',9,'" + giorno + "','CENA')");
            }
            s.executeUpdate("INSERT INTO assegnazione_caposala VALUES (" + settimana + ",'" + giorno + "','CENA',"
                    + (coinvolgeCapo ? 5 : 9) + ",TRUE)");
            if (collegaCapo) s.executeUpdate("INSERT INTO assegnazione_caposala VALUES (" + settimana
                    + ",'" + giorno.plusDays(2) + "','PRANZO',8,TRUE)");
            var r = new RichiestaScambio(null, 5, 8, a, b, StatoScambio.IN_ATTESA_COLLEGA,
                    LocalDateTime.now().minusHours(1), "Prova", null, null, null);
            int id = repo.transazione(tx -> repo.inserisciSeLibera(tx, r));
            // Simula soltanto la risposta del collega, di competenza US14.
            s.executeUpdate("UPDATE richiesta_scambio SET stato='" + (coinvolgeCapo ? "IN_ATTESA_TITOLARE" : "IN_ATTESA_CAPOSALA")
                    + "' WHERE id=" + id);
            return id;
        }
    }

    private String leggi(String sql) throws SQLException {
        try (var c = apri(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
            assertTrue(rs.next());
            return rs.getString(1);
        }
    }

    private String posti(int settimana) throws SQLException {
        return leggi("SELECT GROUP_CONCAT(dipendente_id ORDER BY turno_id,dipendente_id) FROM assegnazione_turno "
                + "WHERE turno_id IN (" + (settimana * 10 + 1) + "," + (settimana * 10 + 2) + ")");
    }

    private String stato(int id) throws SQLException {
        return leggi("SELECT stato FROM richiesta_scambio WHERE id=" + id);
    }

    @Test void rifiutoDelCaposalaConservaIlPiano() throws Exception {
        int id = prepara(1, false);
        var voce = service.dettaglioCaposala(CAPO, CODICE, id);
        service.rifiutaCaposala(CAPO, CODICE, voce.richiesta(), "Copertura");
        assertEquals("RIFIUTATO", stato(id));
        assertEquals("5,9,8", posti(1));
        assertEquals(VoceStoricoScambio.Incarichi.ORDINARIO, nelloStorico(id).incarichi());
    }

    @Test void dueApprovazioniConcorrentiProduconoUnSoloScambioEUnSoloNuovoCaposala() throws Exception {
        int id = prepara(2, true);
        var vista = service.apri(TITOLARE, id);
        var via = new CyclicBarrier(2);
        Callable<Integer> prova = () -> {
            via.await(5, TimeUnit.SECONDS);
            try {
                service.approva(TITOLARE, vista, Map.of(), true);
                return 1;
            } catch (IllegalStateException e) {
                assertTrue(e.getMessage().contains("attesa"));
                return 0;
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var primo = pool.submit(prova);
            var secondo = pool.submit(prova);
            assertEquals(1, primo.get(30, TimeUnit.SECONDS) + secondo.get(30, TimeUnit.SECONDS));
        }
        assertEquals("APPROVATO", stato(id));
        assertEquals("8,5", posti(2));
        assertEquals("8", leggi("SELECT dipendente_id FROM assegnazione_caposala WHERE piano_id=2"));
    }

    @Test void erroreSulResponsabileRipristinaEntrambiITurniEIlCaposala() throws Exception {
        int id = prepara(3, true);
        var assente = new Utente(999, "assente", TipoUtente.TITOLARE, null, "Prova", false);
        var vista = service.apri(assente, id);
        // Il vincolo FK sull'account fallisce nell'ultima scrittura della transazione.
        var errore = assertThrows(SQLException.class, () -> service.approva(assente, vista, Map.of(), true));
        assertEquals(1452, errore.getErrorCode());
        assertEquals("IN_ATTESA_TITOLARE", stato(id));
        assertEquals("5,8", posti(3));
        assertEquals("5", leggi("SELECT dipendente_id FROM assegnazione_caposala WHERE piano_id=3"));
    }

    @Test void assegnazioneRimossaAnnullaLoScambio() throws Exception {
        int id = prepara(4, true);
        try (var c = apri(); var s = c.createStatement()) {
            s.executeUpdate("UPDATE assegnazione_turno SET dipendente_id=9 WHERE turno_id=42");
        }
        service.inAttesa(TITOLARE);
        assertEquals("ANNULLATO", stato(id));
    }

    private LocalDate giorno(int settimana) {
        return LocalDate.now().with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.MONDAY)).plusWeeks(settimana);
    }

    private int ferie(int dipendente, LocalDate data) throws SQLException {
        return assenze.inserisci(new RichiestaAssenza(0, dipendente, "Test", TipoAssenza.FERIE,
                data.atStartOfDay(), data.plusDays(1).atStartOfDay(), "", StatoRichiestaAssenza.IN_ATTESA, ""));
    }

    private int certificato(int dipendente, LocalDate data) throws SQLException {
        var pdf = new CertificatoMalattia(data, data, "prova.pdf", new byte[]{1, 2});
        return certificati.salvaNuova(new RichiestaMalattia(dipendente, "Prova", List.of(pdf)), data.atTime(8, 0));
    }

    @Test void ferieApprovateBloccanoCertificatoEPropostaSoloDelloStessoDipendente() throws Exception {
        var data = giorno(6);
        int id = ferie(5, data);
        try (var c = apri(); var s = c.createStatement()) {
            s.executeUpdate("UPDATE richiesta_assenza SET stato='APPROVATA' WHERE id=" + id);
        }
        assertTrue(assertThrows(IllegalArgumentException.class, () -> certificato(5, data))
                .getMessage().contains("ferie approvate"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> prepara(6, true))
                .getMessage().contains("ferie approvate"));
        assertTrue(certificato(9, data) > 0);
    }

    @Test void certificatoBloccaFerieModificaPermessoEScambioDelCollega() throws Exception {
        var data = giorno(7);
        certificato(8, data);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ferie(8, data))
                .getMessage().contains("certificato"));
        var fine = data.atStartOfDay();
        int id = assenze.inserisci(new RichiestaAssenza(0, 8, "Eva", TipoAssenza.PERMESSO,
                fine.minusHours(1), fine, "", StatoRichiestaAssenza.IN_ATTESA, ""));
        assertThrows(IllegalArgumentException.class, () -> assenze.modificaSeNonApprovata(
                new RichiestaAssenza(id, 8, "Eva", TipoAssenza.PERMESSO, fine.minusHours(1),
                        fine.plusMinutes(1), "", StatoRichiestaAssenza.IN_ATTESA, "")));
        assertEquals(fine, assenze.trovaPerId(id, 8).orElseThrow().fine());
        var errore = assertThrows(IllegalArgumentException.class, () -> prepara(7, true));
        assertTrue(errore.getMessage().contains("collega"));
        assertFalse(errore.getMessage().contains("certificato"));
    }

    @Test void scambioBloccaEntrambiITurniMaNonIlTempoFraLoro() throws Exception {
        var data = giorno(8);
        int id = prepara(8, true);
        assertThrows(IllegalArgumentException.class, () -> ferie(8, data));
        var vista = service.apri(TITOLARE, id);
        service.approva(TITOLARE, vista, Map.of(), true);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> certificato(5, data.plusDays(2)))
                .getMessage().contains("scambio approvato"));
        assertThrows(IllegalArgumentException.class, () -> ferie(8, data.plusDays(1))); // Cena fino alle 00:30.
        var inizio = data.plusDays(1).atTime(0, 30);
        assertTrue(assenze.inserisci(new RichiestaAssenza(0, 8, "Eva", TipoAssenza.PERMESSO,
                inizio, inizio.plusHours(1), "", StatoRichiestaAssenza.IN_ATTESA, "")) > 0);
    }

    @Test void ferieECertificatoSimultaneiProduconoUnaSolaRichiesta() throws Exception {
        var data = giorno(9);
        var via = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var risultati = new ArrayList<Future<Boolean>>();
            for (Callable<Integer> invio : List.<Callable<Integer>>of(() -> ferie(5, data), () -> certificato(5, data))) {
                risultati.add(pool.submit(() -> {
                    via.await(5, TimeUnit.SECONDS);
                    try { invio.call(); return true; }
                    catch (IllegalArgumentException conflitto) {
                        assertTrue(conflitto.getMessage().contains("Impossibile inviare"));
                        return false;
                    }
                }));
            }
            assertNotEquals(risultati.getFirst().get(), risultati.getLast().get());
        }
    }

    @Test void scadenzaRegistrataAlPrimoInizio() throws Exception {
        int id = prepara(5, true);
        var inizio = service.apri(TITOLARE, id).richiesta().turnoRichiedente().inizio();
        repo.inAttesa(inizio);
        assertEquals("SCADUTO", stato(id));
    }
}
