package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * US14 e US21 su un MySQL vero ed effimero, mai sul database dell'applicazione.
 * Solo su richiesta: -Dtest=RichiestaScambioUS14MySqlIT -Dus14.docker=true
 */
@EnabledIfSystemProperty(named = "us14.docker", matches = "true")
class RichiestaScambioUS14MySqlIT {
    private static final String PASSWORD = UUID.randomUUID().toString();
    private static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    private static final LocalDate LUNEDI = LocalDate.of(2027, 3, 1);
    private static final Utente LUCA = new Utente(2, "luca", TipoUtente.DIPENDENTE, 5, "Luca", false);
    private static final Utente EVA = new Utente(3, "eva", TipoUtente.DIPENDENTE, 8, "Eva", false);
    private static final Utente TITOLARE = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private static String container;
    private static String url;

    private static String docker(String... parametri) throws Exception {
        var comando = new ArrayList<>(List.of("docker"));
        comando.addAll(List.of(parametri));
        var processo = new ProcessBuilder(comando).redirectError(ProcessBuilder.Redirect.INHERIT);
        processo.environment().put("MYSQL_PASSWORD", PASSWORD);
        var p = processo.start();
        if (!p.waitFor(60, TimeUnit.SECONDS)) {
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
                "-e", "MYSQL_DATABASE=us14_test", "-e", "MYSQL_USER=prova", "-e", "MYSQL_PASSWORD", "mysql:8.4");
        url = "jdbc:mysql://" + docker("port", container, "3306/tcp")
                + "/us14_test?allowPublicKeyRetrieval=true&sslMode=DISABLED&connectTimeout=2000&socketTimeout=15000";
        for (int i = 0; ; i++) {
            try (var c = apri()) { break; }
            catch (SQLException e) {
                if (i >= 90) throw e;
                Thread.sleep(1000);
            }
        }
        // Gli script di inizializzazione reali, esclusi i dati di prova.
        try (var c = apri(); var s = c.createStatement(); var file = Files.list(Path.of("db", "init"))) {
            for (Path script : file.filter(f -> !f.getFileName().toString().startsWith("02_")).sorted().toList()) {
                var testo = Files.readString(script).replaceAll("(?m)^\\s*--.*$", "");
                for (String sql : testo.split(";")) if (!sql.isBlank()) s.execute(sql);
            }
        }
    }

    @AfterAll static void termina() throws Exception {
        if (container != null) docker("stop", "--time", "10", container);
    }

    // Luca lavora lunedì a pranzo, Eva martedì a pranzo; stessa qualifica.
    @BeforeEach void dati() throws SQLException {
        try (var c = apri(); var s = c.createStatement()) {
            s.execute("SET FOREIGN_KEY_CHECKS=0");
            for (String t : List.of("richiesta_scambio", "codice_servizio_caposala", "assenza", "assegnazione_turno", "turno", "assegnazione_caposala",
                    "piano", "contratto", "utente", "dipendente")) {
                s.execute("DELETE FROM " + t);
            }
            s.execute("SET FOREIGN_KEY_CHECKS=1");
            s.execute("INSERT INTO dipendente VALUES (5,'Luca','Verdi','CAMERIERE'),(8,'Eva','Bruni','CAMERIERE')");
            s.execute("INSERT INTO utente VALUES (1,'titolare','x','TITOLARE',NULL),(2,'luca','x','DIPENDENTE',5),"
                    + "(3,'eva','x','DIPENDENTE',8)");
            s.execute("INSERT INTO contratto (dipendente_id,tipo,ore_settimanali,costo_orario,data_inizio) "
                    + "VALUES (5,'FULL_TIME',40,10,'2025-01-01'),(8,'FULL_TIME',40,12,'2025-01-01')");
            s.execute("INSERT INTO piano VALUES (1,'2027-03-01')");
            s.execute("INSERT INTO turno VALUES "
                    + "(1,1,'PRANZO','CAMERIERE','2027-03-01 11:30','2027-03-01 16:00',1),"
                    + "(2,1,'PRANZO','CAMERIERE','2027-03-02 11:30','2027-03-02 16:00',1)");
            s.execute("INSERT INTO assegnazione_turno (turno_id,dipendente_id) VALUES (1,5),(2,8)");
        }
    }

    private static RichiestaScambioService servizio(String ora) {
        var orologio = Clock.fixed(LocalDateTime.parse(ora).atZone(ROMA).toInstant(), ROMA);
        return new RichiestaScambioService(
                new RichiestaScambioRepository(RichiestaScambioUS14MySqlIT::apri, orologio), orologio);
    }

    private static int inviaDaLuca(RichiestaScambioService s) throws SQLException {
        var mio = s.mieiTurni(LUCA, LUNEDI).getFirst();
        var suo = s.turniDeiColleghi(LUCA, mio.turno()).getFirst();
        assertEquals("Eva Bruni", suo.nome());
        return s.invia(LUCA, mio.turno(), suo, "Visita");
    }

    private static int richieste() throws SQLException {
        try (var c = apri(); var s = c.createStatement();
             var r = s.executeQuery("SELECT COUNT(*) FROM richiesta_scambio")) {
            r.next();
            return r.getInt(1);
        }
    }

    @Test void laPropostaPassaAlCollegaEPoiAlCaposala() throws Exception {
        var s = servizio("2027-02-27T09:00");
        inviaDaLuca(s);
        var voce = s.elenco(EVA).getFirst();
        assertEquals(StatoScambio.IN_ATTESA_COLLEGA, voce.richiesta().stato());
        assertThrows(SecurityException.class, () -> s.accetta(LUCA, voce.richiesta()));
        assertEquals(StatoScambio.IN_ATTESA_CAPOSALA, s.accetta(EVA, voce.richiesta()));
        assertEquals(StatoScambio.IN_ATTESA_CAPOSALA, s.elenco(LUCA).getFirst().richiesta().stato());
        assertThrows(IllegalStateException.class, () -> s.accetta(EVA, voce.richiesta()));
    }

    @Test void ilRifiutoDelCollegaChiudeLaRichiesta() throws Exception {
        var s = servizio("2027-02-27T09:00");
        inviaDaLuca(s);
        s.rifiuta(EVA, s.elenco(EVA).getFirst().richiesta());
        assertEquals(StatoScambio.RIFIUTATO_COLLEGA, s.elenco(LUCA).getFirst().richiesta().stato());
    }

    @Test void esattamenteTreOrePrimaSiPuoEMenoNo() throws Exception {
        var mio = servizio("2027-02-27T09:00").mieiTurni(LUCA, LUNEDI).getFirst();
        var suo = servizio("2027-02-27T09:00").turniDeiColleghi(LUCA, mio.turno()).getFirst();
        var tardi = servizio("2027-03-01T08:31");
        assertTrue(tardi.mieiTurni(LUCA, LUNEDI).isEmpty());
        var errore = assertThrows(IllegalStateException.class, () -> tardi.invia(LUCA, mio.turno(), suo, null));
        assertTrue(errore.getMessage().contains("3 ore"));
        assertEquals(0, richieste());
        servizio("2027-03-01T08:30").invia(LUCA, mio.turno(), suo, null);
        assertEquals(1, richieste());
    }

    @Test void chiRispondeTroppoTardiNonPuoAccettare() throws Exception {
        inviaDaLuca(servizio("2027-02-27T09:00"));
        var tardi = servizio("2027-03-01T09:00");
        var voce = tardi.elenco(EVA).getFirst();
        assertThrows(IllegalStateException.class, () -> tardi.accetta(EVA, voce.richiesta()));
        assertEquals(StatoScambio.IN_ATTESA_COLLEGA, tardi.elenco(EVA).getFirst().richiesta().stato());
    }

    @Test void unaRegolaViolataNonLasciaPartireLaRichiesta() throws Exception {
        try (var c = apri(); var s = c.createStatement()) {
            // Con 5 ore di contratto Luca regge il pranzo (4 h 30) ma non la cena (6 h 30).
            s.execute("INSERT INTO turno VALUES (3,1,'CENA','CAMERIERE','2027-03-03 18:00','2027-03-04 00:30',1)");
            s.execute("INSERT INTO assegnazione_turno (turno_id,dipendente_id) VALUES (3,8)");
            s.execute("UPDATE contratto SET ore_settimanali=5 WHERE dipendente_id=5");
        }
        var s = servizio("2027-02-27T09:00");
        var mio = s.mieiTurni(LUCA, LUNEDI).getFirst();
        var cena = s.turniDeiColleghi(LUCA, mio.turno()).stream()
                .filter(p -> p.turno().servizio() == Servizio.CENA).findFirst().orElseThrow();
        var errore = assertThrows(IllegalStateException.class, () -> s.invia(LUCA, mio.turno(), cena, null));
        assertTrue(errore.getMessage().contains("non rispetta le regole"), errore.getMessage());
        assertEquals(0, richieste());
    }

    /**
     * Regola del gruppo: il caposala decide solo gli scambi tra due dipendenti del suo servizio;
     * se è coinvolto almeno un caposala decide il titolare. Nello storico finiscono tutti.
     */
    @Test void ilCaposalaDecideSoloTraDipendentiEIlTitolareVedeTutto() throws Exception {
        // Anna è caposala il lunedì a pranzo, Marco il martedì a pranzo.
        try (var c = apri(); var s = c.createStatement()) {
            s.execute("INSERT INTO dipendente VALUES (9,'Anna','Neri','CAMERIERE'),(10,'Marco','Rota','CAMERIERE')");
            s.execute("INSERT INTO utente VALUES (4,'anna','x','DIPENDENTE',9),(5,'marco','x','DIPENDENTE',10)");
            s.execute("INSERT INTO contratto (dipendente_id,tipo,ore_settimanali,costo_orario,data_inizio) "
                    + "VALUES (9,'FULL_TIME',40,10,'2025-01-01'),(10,'FULL_TIME',40,10,'2025-01-01')");
            s.execute("INSERT INTO assegnazione_turno (turno_id,dipendente_id) VALUES (1,9),(2,10)");
            s.execute("INSERT INTO assegnazione_caposala VALUES (1,'2027-03-01','PRANZO',9,TRUE),"
                    + "(1,'2027-03-02','PRANZO',10,TRUE)");
            s.execute("INSERT INTO codice_servizio_caposala VALUES ('" + "A".repeat(32) + "',9,'2027-03-01','PRANZO')");
        }
        var anna = new Utente(4, "anna", TipoUtente.DIPENDENTE, 9, "Anna", false);
        var marco = new Utente(5, "marco", TipoUtente.DIPENDENTE, 10, "Marco", false);
        var orologio = Clock.fixed(LocalDateTime.parse("2027-02-27T09:00").atZone(ROMA).toInstant(), ROMA);
        var repository = new RichiestaScambioRepository(RichiestaScambioUS14MySqlIT::apri, orologio);
        var decisioni = new ApprovazioneScambioService(new VerificaScambioService(), repository, orologio);
        var scambi = servizio("2027-02-27T09:00");
        String codice = "A".repeat(32);

        // Dipendente - dipendente: al caposala, mai al titolare.
        assertEquals(StatoScambio.IN_ATTESA_CAPOSALA, proponiEAccetta(scambi, LUCA, EVA));
        assertTrue(decisioni.inAttesa(TITOLARE).isEmpty());
        var daCapo = decisioni.inAttesaCaposala(anna, codice);
        assertEquals(1, daCapo.size());
        decisioni.rifiutaCaposala(anna, codice, daCapo.getFirst().richiesta(), "Serve Luca");

        // Caposala - dipendente, dipendente - caposala, caposala - caposala: al titolare.
        for (var coppia : List.of(List.of(anna, EVA), List.of(LUCA, marco), List.of(anna, marco))) {
            assertEquals(StatoScambio.IN_ATTESA_TITOLARE, proponiEAccetta(scambi, coppia.get(0), coppia.get(1)));
            assertTrue(decisioni.inAttesaCaposala(anna, codice).isEmpty());
            var daTitolare = decisioni.inAttesa(TITOLARE);
            assertEquals(1, daTitolare.size());
            decisioni.rifiuta(TITOLARE, daTitolare.getFirst().richiesta(), "No");
        }

        var storico = new StoricoScambiService(new StoricoScambiRepository(RichiestaScambioUS14MySqlIT::apri, orologio))
                .elenco(TITOLARE);
        assertEquals(4, storico.size());
        assertEquals(Set.of(VoceStoricoScambio.Incarichi.ORDINARIO, VoceStoricoScambio.Incarichi.RICHIEDENTE,
                VoceStoricoScambio.Incarichi.DESTINATARIO, VoceStoricoScambio.Incarichi.ENTRAMBI),
                storico.stream().map(VoceStoricoScambio::incarichi).collect(java.util.stream.Collectors.toSet()));
    }

    /** Il primo turno di chi propone in cambio del primo turno del collega, che poi accetta. */
    private static StatoScambio proponiEAccetta(RichiestaScambioService s, Utente da, Utente a) throws SQLException {
        var mio = s.mieiTurni(da, LUNEDI).getFirst();
        var suo = s.turniDeiColleghi(da, mio.turno()).stream()
                .filter(p -> p.dipendenteId() == a.dipendenteId()).findFirst().orElseThrow();
        int id = s.invia(da, mio.turno(), suo, null);
        var richiesta = s.elenco(a).stream().filter(v -> v.richiesta().id() == id).findFirst().orElseThrow();
        return s.accetta(a, richiesta.richiesta());
    }

    @Test void leOreVannoAChiHaIlTurnoNelPiano() throws Exception {
        var orologio = Clock.fixed(LocalDateTime.parse("2027-04-02T09:00").atZone(ROMA).toInstant(), ROMA);
        var conto = new ConsuntivoService(new ConsuntivoRepository(RichiestaScambioUS14MySqlIT::apri), orologio);
        try (var c = apri(); var s = c.createStatement()) {
            // Come dopo una sostituzione: il turno di lunedì passa da Luca a Eva.
            s.execute("UPDATE assegnazione_turno SET dipendente_id=8 WHERE turno_id=1");
            s.execute("INSERT INTO assenza (dipendente_id,inizio,fine,tipo,riferimento_id) "
                    + "VALUES (8,'2027-03-02 00:00','2027-03-03 00:00','FERIE',1)");
        }
        var righe = conto.riepilogoMensile(TITOLARE, YearMonth.of(2027, 3));
        var eva = righe.stream().filter(r -> r.dipendenteId() == 8).findFirst().orElseThrow();
        var luca = righe.stream().filter(r -> r.dipendenteId() == 5).findFirst().orElseThrow();
        assertEquals(270, eva.minuti());
        // Il turno di lunedì (4 h 30) più un giorno di ferie pagato (6 h 40), a 12 euro.
        assertEquals("134.00", eva.retribuzione().toPlainString());
        assertEquals(400, eva.ferie().minutiFerie());
        assertEquals(0, luca.minuti());
    }
}
