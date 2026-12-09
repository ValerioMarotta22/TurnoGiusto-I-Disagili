package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.AccessoServizioCaposala;
import it.disagili.turnogiusto.model.Servizio;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JDBC simulato: verifica conversione, parametri, errori e gestione delle risorse.
 * Nessun database viene aperto o modificato. Queste prove NON eseguono SQL:
 * correttezza dei join e compatibilita con MySQL richiederanno test di integrazione
 * dopo aver definito la tabella dei codici nella migrazione 11.
 */
class GestioneCaposalaRepositoryTest {
    private static final LocalDate GIORNO = LocalDate.of(2026, 12, 13);
    private static final String CODICE = "0123456789ABCDEF0123456789ABCDEF";

    @Test
    void visibilitaMenuUsaDipendenteEOraSenzaRichiedereUnCodiceEsistente() throws SQLException {
        var jdbc = new JdbcSimulato();
        var clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-13T23:30:00Z"), java.time.ZoneOffset.UTC);
        var repository = new GestioneCaposalaRepository(jdbc::connessione, () -> CODICE, clock);
        assertTrue(repository.haServiziComeCaposala(5));
        assertEquals(Map.of(1, 5, 2, GIORNO.plusDays(1).atTime(0, 30)), jdbc.parametri);
        assertFalse(jdbc.sql.contains("codice_servizio_caposala"));
        assertTrue(jdbc.sql.contains("MAX(f.fine)"));
        assertTrue(jdbc.sql.contains(") > ?"));
        assertEquals(List.of("risultato", "statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void nessunServizioAutorizzatoNascondeIlMenu() throws SQLException {
        var jdbc = new JdbcSimulato();
        jdbc.numeroRighe = 0;
        assertFalse(new GestioneCaposalaRepository(jdbc::connessione).haServiziComeCaposala(5));
        assertEquals(List.of("risultato", "statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void erroreLetturaDelMenuNonDiventaUnAutorizzazione() {
        var jdbc = new JdbcSimulato();
        jdbc.errore = new SQLException("Lettura fallita");
        assertSame(jdbc.errore, assertThrows(SQLException.class,
                () -> new GestioneCaposalaRepository(jdbc::connessione).haServiziComeCaposala(5)));
        assertEquals(List.of("statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void ricercaServiziRifiutaIdNonValidiPrimaDiAprireConnessioni() {
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non aprire connessioni");
        });
        assertThrows(IllegalArgumentException.class, () -> repository.haServiziComeCaposala(0));
        assertThrows(IllegalArgumentException.class, () -> repository.haServiziComeCaposala(-1));
    }

    @Test
    void letturaPassaAllaQueryLOraItalianaConLimiteStretto() throws SQLException {
        var jdbc = new JdbcSimulato();
        var clock = java.time.Clock.fixed(java.time.Instant.parse("2026-12-13T23:30:00Z"), java.time.ZoneOffset.UTC);
        new GestioneCaposalaRepository(jdbc::connessione, () -> CODICE, clock).trovaAccesso("ABC123", 5);
        assertEquals(GIORNO.plusDays(1).atTime(0, 30), jdbc.parametri.get(3));
        // Controllo strutturale SQL: l'esecuzione di MAX su MySQL resta da verificare.
        assertTrue(jdbc.sql.contains("MAX(f.fine)"));
        assertTrue(jdbc.sql.contains("f.servizio = ac.servizio) > ?"));
    }

    @Test
    void creaUnCodiceCasualeESoloDopoIlCommitLoRestituisce() throws SQLException {
        var db = new TransazioneSimulata();
        var accesso = new GestioneCaposalaRepository(db::connessione)
                .ottieniOCreaAccesso(5, GIORNO, Servizio.CENA);
        assertTrue(accesso.codice().matches("[0-9A-F]{32}"));
        assertEquals(accesso.codice(), db.salvati.get(List.of(5, GIORNO, "CENA")));
        assertEquals(List.of("inizio", "incarico", "codice", "inserisci", "commit", "chiudi"), db.eventi);
    }

    @Test
    void riaperturaDelloStessoServizioRiusaIlCodicePersistito() throws SQLException {
        var db = new TransazioneSimulata();
        var repository = new GestioneCaposalaRepository(db::connessione, () -> CODICE);
        var primo = repository.ottieniOCreaAccesso(5, GIORNO, Servizio.CENA);
        db.eventi.clear();
        var secondo = new GestioneCaposalaRepository(db::connessione, () -> {
            throw new AssertionError("Non deve generare un altro codice");
        }).ottieniOCreaAccesso(5, GIORNO, Servizio.CENA);
        assertEquals(primo, secondo);
        assertEquals(List.of("inizio", "incarico", "codice", "commit", "chiudi"), db.eventi);
    }

    @Test
    void unCodiceEsistenteNonBypassaLaVerificaDellIncarico() {
        var db = new TransazioneSimulata();
        db.salvati.put(List.of(5, GIORNO, "CENA"), CODICE);
        db.incaricoValido = false;
        assertThrows(IllegalArgumentException.class, () -> new GestioneCaposalaRepository(db::connessione)
                .ottieniOCreaAccesso(5, GIORNO, Servizio.CENA));
        assertEquals(List.of("inizio", "incarico", "rollback", "chiudi"), db.eventi);
        assertEquals(1, db.salvati.size());
    }

    @Test
    void servizioGiornoEDipendenteDiversiNonCondividonoIlCodice() throws SQLException {
        var db = new TransazioneSimulata();
        int[] progressivo = {0};
        var repository = new GestioneCaposalaRepository(db::connessione,
                () -> String.format("%032X", ++progressivo[0]));
        var risultati = List.of(
                repository.ottieniOCreaAccesso(5, GIORNO, Servizio.CENA),
                repository.ottieniOCreaAccesso(5, GIORNO, Servizio.PRANZO),
                repository.ottieniOCreaAccesso(5, GIORNO.plusDays(1), Servizio.CENA),
                repository.ottieniOCreaAccesso(6, GIORNO, Servizio.CENA));
        assertEquals(4, risultati.stream().map(AccessoServizioCaposala::codice).distinct().count());
        assertEquals(4, db.salvati.size());
    }

    @Test
    void erroreDiInserimentoAnnullaLaTransazione() {
        var db = new TransazioneSimulata();
        db.erroreInserimento = new SQLException("Inserimento fallito");
        assertSame(db.erroreInserimento, assertThrows(SQLException.class,
                () -> new GestioneCaposalaRepository(db::connessione)
                        .ottieniOCreaAccesso(5, GIORNO, Servizio.CENA)));
        assertTrue(db.salvati.isEmpty());
        assertFalse(db.eventi.contains("commit"));
        assertEquals(List.of("rollback", "chiudi"), db.eventi.subList(db.eventi.size() - 2, db.eventi.size()));
    }

    @Test
    void erroreDiCommitNonRestituisceUnCodiceNonConfermato() {
        var db = new TransazioneSimulata();
        db.erroreCommit = new SQLException("Commit fallito");
        assertSame(db.erroreCommit, assertThrows(SQLException.class,
                () -> new GestioneCaposalaRepository(db::connessione)
                        .ottieniOCreaAccesso(5, GIORNO, Servizio.CENA)));
        assertTrue(db.salvati.isEmpty());
        assertTrue(db.eventi.contains("rollback"));
    }

    @Test
    void unaCollisioneGeneraUnNuovoCodiceSenzaSovrascrivereQuelloAltrui() throws SQLException {
        var db = new TransazioneSimulata();
        db.salvati.put(List.of(6, GIORNO, "PRANZO"), CODICE);
        String nuovo = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
        int[] tentativi = {0};
        var repository = new GestioneCaposalaRepository(db::connessione,
                () -> tentativi[0]++ == 0 ? CODICE : nuovo);
        assertEquals(nuovo, repository.ottieniOCreaAccesso(5, GIORNO, Servizio.CENA).codice());
        assertEquals(CODICE, db.salvati.get(List.of(6, GIORNO, "PRANZO")));
        assertEquals(2, tentativi[0]);
    }

    @Test
    void collisioniRipetuteSiFermanoDopoTreTentativi() {
        var db = new TransazioneSimulata();
        db.salvati.put(List.of(6, GIORNO, "PRANZO"), CODICE);
        var repository = new GestioneCaposalaRepository(db::connessione, () -> CODICE);
        assertThrows(SQLException.class, () -> repository.ottieniOCreaAccesso(5, GIORNO, Servizio.CENA));
        assertEquals(3, db.eventi.stream().filter("inserisci"::equals).count());
        assertEquals(1, db.salvati.size());
        assertTrue(db.eventi.contains("rollback"));
    }

    @Test
    void codiceGeneratoNonValidoCausaRollbackPrimaDellInserimento() {
        var db = new TransazioneSimulata();
        var repository = new GestioneCaposalaRepository(db::connessione, () -> "troppo-corto");
        assertThrows(IllegalStateException.class, () -> repository.ottieniOCreaAccesso(5, GIORNO, Servizio.CENA));
        assertFalse(db.eventi.contains("inserisci"));
        assertTrue(db.eventi.contains("rollback"));
    }

    @Test
    void parametriInvalidiNonApronoLaTransazioneDiCreazione() {
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non deve aprire connessioni");
        });
        assertThrows(IllegalArgumentException.class, () -> repository.ottieniOCreaAccesso(0, GIORNO, Servizio.CENA));
        assertThrows(NullPointerException.class, () -> repository.ottieniOCreaAccesso(5, null, Servizio.CENA));
        assertThrows(NullPointerException.class, () -> repository.ottieniOCreaAccesso(5, GIORNO, null));
    }

    /**
     * Simula commit e rollback e i vincoli di unicita per le prove del flusso Java.
     * Non dimostra i lock reali o la concorrenza MySQL: serviranno prove di integrazione.
     */
    private static class TransazioneSimulata {
        final Map<List<Object>, String> salvati = new HashMap<>();
        final Map<List<Object>, String> pendenti = new HashMap<>();
        final List<String> eventi = new ArrayList<>();
        boolean incaricoValido = true;
        SQLException erroreInserimento;
        SQLException erroreCommit;

        Connection connessione() {
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, metodo, args) -> {
                        switch (metodo.getName()) {
                            case "setAutoCommit": assertEquals(false, args[0]); eventi.add("inizio"); return null;
                            case "prepareStatement": return statement((String) args[0]);
                            case "commit":
                                eventi.add("commit");
                                if (erroreCommit != null) throw erroreCommit;
                                salvati.putAll(pendenti); pendenti.clear(); return null;
                            case "rollback": eventi.add("rollback"); pendenti.clear(); return null;
                            case "close": eventi.add("chiudi"); return null;
                            default: throw new AssertionError(metodo.getName());
                        }
                    });
        }

        PreparedStatement statement(String sql) {
            Map<Integer, Object> parametri = new HashMap<>();
            return (PreparedStatement) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{PreparedStatement.class}, (proxy, metodo, args) -> {
                        switch (metodo.getName()) {
                            case "setInt", "setString", "setObject":
                                parametri.put((Integer) args[0], args[1]); return null;
                            case "executeQuery": {
                                assertTrue(sql.contains("FOR UPDATE"));
                                var chiave = List.of(parametri.get(1), parametri.get(2), parametri.get(3));
                                if (sql.contains("FROM assegnazione_caposala")) {
                                    assertTrue(sql.contains("MAX(f.fine)"));
                                    assertTrue(sql.contains("f.servizio = ac.servizio) > ?"));
                                    assertInstanceOf(java.time.LocalDateTime.class, parametri.get(4));
                                    eventi.add("incarico");
                                    return righe(incaricoValido, null);
                                }
                                assertTrue(sql.contains("SELECT codice FROM codice_servizio_caposala"));
                                eventi.add("codice");
                                return righe(salvati.containsKey(chiave), salvati.get(chiave));
                            }
                            case "executeUpdate": {
                                assertTrue(sql.startsWith("INSERT INTO codice_servizio_caposala"));
                                eventi.add("inserisci");
                                if (erroreInserimento != null) throw erroreInserimento;
                                var chiave = List.of(parametri.get(1), parametri.get(2), parametri.get(3));
                                String codice = (String) parametri.get(4);
                                if (salvati.containsKey(chiave) || salvati.containsValue(codice)) {
                                    throw new SQLException("Chiave duplicata", "23000", 1062);
                                }
                                pendenti.put(chiave, codice); return 1;
                            }
                            case "close": return null;
                            default: throw new AssertionError(metodo.getName());
                        }
                    });
        }

        ResultSet righe(boolean presente, String codice) {
            int[] indice = {0};
            return (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{ResultSet.class}, (proxy, metodo, args) -> switch (metodo.getName()) {
                        case "next" -> indice[0]++ == 0 && presente;
                        case "getString" -> codice;
                        case "close" -> null;
                        default -> throw new AssertionError(metodo.getName());
                    });
        }
    }

    @Test
    void rileggeAccessoEChiudeLeRisorseDiCuiEProprietario() throws SQLException {
        var jdbc = new JdbcSimulato();
        var accesso = new GestioneCaposalaRepository(jdbc::connessione)
                .trovaAccesso(" ABC123 ", 5).orElseThrow();
        assertEquals(new AccessoServizioCaposala("ABC123", 5, GIORNO, Servizio.CENA), accesso);
        assertEquals("ABC123", jdbc.parametri.get(1));
        assertEquals(5, jdbc.parametri.get(2));
        assertInstanceOf(java.time.LocalDateTime.class, jdbc.parametri.get(3));
        assertEquals(List.of("risultato", "statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void restituisceVuotoQuandoLaQueryNonTrovaUnAccessoAutorizzato() throws SQLException {
        var jdbc = new JdbcSimulato();
        jdbc.numeroRighe = 0;
        assertTrue(new GestioneCaposalaRepository(jdbc::connessione).trovaAccesso("ABC123", 5).isEmpty());
        assertEquals(List.of("risultato", "statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void nonChiudeNeGestisceLaTransazioneDelChiamante() throws SQLException {
        var jdbc = new JdbcSimulato();
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non deve aprire un'altra connessione");
        });
        assertTrue(repository.trovaAccesso(jdbc.connessione(), "ABC123", 5).isPresent());
        assertEquals(List.of("risultato", "statement"), jdbc.chiusure);
        // Il simulatore rifiuta commit, rollback e setAutoCommit se chiamati.
    }

    @Test
    void rifiutaParametriInvalidiPrimaDiAprireIlDatabase() {
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non deve aprire il database");
        });
        for (String codice : new String[]{null, "", " \t "}) {
            assertThrows(IllegalArgumentException.class, () -> repository.trovaAccesso(codice, 5));
        }
        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class, () -> repository.trovaAccesso("ABC123", id));
        }
    }

    @Test
    void trattaIlCodiceComeParametroENonComeParteDellaQuery() throws SQLException {
        var jdbc = new JdbcSimulato();
        jdbc.numeroRighe = 0;
        String codice = "' OR 1=1 --";
        new GestioneCaposalaRepository(jdbc::connessione).trovaAccesso(codice, 5);
        assertEquals(codice, jdbc.parametri.get(1));
        assertFalse(jdbc.sql.contains(codice));
        // Contratto minimo della query: ricerca per proprietario e incarico attuale.
        assertTrue(jdbc.sql.contains("c.dipendente_id = ?"));
        assertTrue(jdbc.sql.contains("EXISTS"));
        assertTrue(jdbc.sql.contains("ac.confermato = TRUE"));
    }

    @Test
    void propagaErroreSqlChiudendoLeRisorse() {
        var jdbc = new JdbcSimulato();
        jdbc.errore = new SQLException("Lettura fallita");
        var repository = new GestioneCaposalaRepository(jdbc::connessione);
        assertSame(jdbc.errore, assertThrows(SQLException.class,
                () -> repository.trovaAccesso("ABC123", 5)));
        assertEquals(List.of("statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void unErroreSqlNonChiudeLaConnessioneDelChiamante() {
        var jdbc = new JdbcSimulato();
        jdbc.errore = new SQLException("Lettura fallita");
        var repository = new GestioneCaposalaRepository(jdbc::connessione);
        assertSame(jdbc.errore, assertThrows(SQLException.class,
                () -> repository.trovaAccesso(jdbc.connessione(), "ABC123", 5)));
        assertEquals(List.of("statement"), jdbc.chiusure);
    }

    @Test
    void rifiutaRisultatiDuplicatiSenzaSceglierneUno() {
        var jdbc = new JdbcSimulato();
        jdbc.numeroRighe = 2;
        assertThrows(SQLException.class,
                () -> new GestioneCaposalaRepository(jdbc::connessione).trovaAccesso("ABC123", 5));
        assertEquals(List.of("risultato", "statement", "connessione"), jdbc.chiusure);
    }

    @Test
    void segnalaDatiPersistitiNonValidiComeErroreDiLettura() {
        var jdbc = new JdbcSimulato();
        jdbc.servizio = "SCONOSCIUTO";
        var errore = assertThrows(SQLException.class,
                () -> new GestioneCaposalaRepository(jdbc::connessione).trovaAccesso("ABC123", 5));
        assertInstanceOf(IllegalArgumentException.class, errore.getCause());
        assertEquals(List.of("risultato", "statement", "connessione"), jdbc.chiusure);
    }

    /** Simula solo le operazioni JDBC previste, rifiutando ogni chiamata inattesa. */
    private static class JdbcSimulato {
        int numeroRighe = 1;
        String servizio = "CENA";
        String sql;
        SQLException errore;
        final Map<Integer, Object> parametri = new HashMap<>();
        final List<String> chiusure = new ArrayList<>();

        Connection connessione() {
            return (Connection) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{Connection.class}, (proxy, metodo, args) -> {
                        switch (metodo.getName()) {
                            case "prepareStatement":
                                sql = (String) args[0];
                                return statement();
                            case "close": chiusure.add("connessione"); return null;
                            default: throw new AssertionError("Connessione: " + metodo.getName());
                        }
                    });
        }

        PreparedStatement statement() {
            return (PreparedStatement) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{PreparedStatement.class}, (proxy, metodo, args) -> {
                        switch (metodo.getName()) {
                            case "setString", "setInt", "setObject": parametri.put((Integer) args[0], args[1]); return null;
                            case "executeQuery":
                                if (errore != null) throw errore;
                                return risultato();
                            case "close": chiusure.add("statement"); return null;
                            default: throw new AssertionError("Statement: " + metodo.getName());
                        }
                    });
        }

        ResultSet risultato() {
            int[] indice = {0};
            return (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{ResultSet.class}, (proxy, metodo, args) -> {
                        switch (metodo.getName()) {
                            case "next": return indice[0]++ < numeroRighe;
                            case "getString": return switch ((String) args[0]) {
                                case "codice" -> "ABC123";
                                case "servizio" -> servizio;
                                default -> throw new AssertionError(args[0]);
                            };
                            case "getInt": assertEquals("dipendente_id", args[0]); return 5;
                            case "getObject": assertEquals("giorno", args[0]); return GIORNO;
                            case "close": chiusure.add("risultato"); return null;
                            default: throw new AssertionError("Risultato: " + metodo.getName());
                        }
                    });
        }
    }
}
