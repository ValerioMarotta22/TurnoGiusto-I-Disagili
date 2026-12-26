package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.CertificatoMalattia;
import it.disagili.turnogiusto.model.RichiestaMalattia;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Test del protocollo JDBC con connessioni simulate, senza MySQL.
 * Verificano parametri, commit, rollback e chiusure, non l'esecuzione reale
 * dello SQL o i vincoli del database: quelli richiederanno test di integrazione.
 */
class RichiestaMalattiaRepositoryTest {
    private static final LocalDateTime INVIO = LocalDateTime.of(2026, 12, 7, 10, 0);

    @Test
    void prorogaRileggeConBloccoEConfermaSoloDopoControlloEInserimento() throws Exception {
        // Simulazione JDBC: dimostra ordine, filtro e rollback richiesto, non il lock reale MySQL.
        for (String caso : List.of("ok", "altrui", "nonValida", "errorePdf", "sovrapposta")) {
            var eventi = new ArrayList<String>();
            var connessione = JdbcSimulato.proxy(Connection.class, (o, m, a) -> {
                switch (m.getName()) {
                    case "setAutoCommit": assertEquals(false, a[0]); return null;
                    case "commit", "rollback", "close": eventi.add(m.getName()); return null;
                    case "prepareStatement":
                        String sql = (String) a[0];
                        if (sql.contains(" AS conflitto")) return periodoLibero();
                        if (sql.startsWith("SELECT id FROM dipendente") || sql.startsWith("SELECT m.richiesta_id")) {
                            return controllo(sql, caso.equals("sovrapposta") ? 1 : 0, eventi);
                        }
                        boolean richiesta = sql.startsWith("SELECT titolo");
                        boolean inserimento = sql.contains("INSERT INTO");
                        if (richiesta) {
                            assertTrue(sql.contains("AND dipendente_id = ?"));
                            assertTrue(sql.endsWith("FOR UPDATE"));
                        }
                        var parametri = new HashMap<Integer, Object>();
                        return JdbcSimulato.proxy(PreparedStatement.class, (p, metodo, valori) -> {
                            switch (metodo.getName()) {
                                case "setInt", "setObject", "setString", "setBytes":
                                    parametri.put((Integer) valori[0], valori[1]); return null;
                                case "close": return null;
                                case "executeUpdate":
                                    assertTrue(inserimento);
                                    assertEquals(42, parametri.get(1));
                                    if (sql.contains("INSERT INTO certificato_servizio")) {
                                        eventi.add("collega"); return 0;
                                    }
                                    eventi.add("inserisci");
                                    if (caso.equals("errorePdf")) throw new SQLException("errore PDF");
                                    return 1;
                                case "executeQuery":
                                    assertEquals(42, parametri.get(1));
                                    if (richiesta) assertEquals(5, parametri.get(2));
                                    eventi.add(richiesta ? "blocca" : "leggiDocumenti");
                                    int[] riga = {0};
                                    return JdbcSimulato.proxy(ResultSet.class, (r, metodoRiga, colonne) -> switch (metodoRiga.getName()) {
                                        case "next" -> riga[0]++ == 0 && !(richiesta && caso.equals("altrui"));
                                        case "getString" -> richiesta ? "Malattia" : switch ((String) colonne[0]) {
                                            case "stato" -> "RIFIUTATO";
                                            case "nota_caposala" -> "Documento illeggibile";
                                            case "motivo_rifiuto" -> null;
                                            default -> "vecchio.pdf";
                                        };
                                        case "getObject" -> INVIO.toLocalDate();
                                        case "getBytes" -> new byte[]{1, 2, 3};
                                        case "close" -> null;
                                        default -> throw new AssertionError(metodoRiga.getName());
                                    });
                                default: throw new AssertionError(metodo.getName());
                            }
                        });
                    default: throw new AssertionError(m.getName());
                }
            });
            var repository = new RichiestaMalattiaRepository(() -> connessione);
            org.junit.jupiter.api.function.Executable operazione = () -> repository.aggiungiProroga(
                    42, 5, new CertificatoMalattia(INVIO.toLocalDate().plusDays(1), INVIO.toLocalDate().plusDays(2),
                            "proroga.pdf", new byte[]{1}), INVIO, corrente -> {
                        eventi.add("verifica");
                        assertEquals("vecchio.pdf", corrente.certificati().getFirst().nomeFile());
                        assertEquals(it.disagili.turnogiusto.model.StatoCertificato.RIFIUTATO,
                                corrente.certificati().getFirst().stato());
                        assertEquals("Documento illeggibile", corrente.certificati().getFirst().notaCaposala());
                        if (caso.equals("nonValida")) throw new IllegalArgumentException("termine scaduto");
                    });
            if (caso.equals("ok")) {
                assertDoesNotThrow(operazione);
                assertEquals(List.of("dipendente", "blocca", "leggiDocumenti", "verifica", "periodi",
                        "inserisci", "collega", "commit", "close"), eventi);
            } else {
                assertThrows(Exception.class, operazione);
                assertFalse(eventi.contains("commit"));
                assertTrue(eventi.contains("rollback"));
                if (!caso.equals("errorePdf")) assertFalse(eventi.contains("inserisci"));
                assertEquals("close", eventi.getLast());
            }
        }
    }

    @Test
    void elencoUsaFiltroOrdinamentoEChiudeLeRisorseSenzaLeggerePdf() throws Exception {
        var chiusure = new ArrayList<String>();
        var parametri = new HashMap<Integer, Object>();
        int[] posizione = {-1};
        var risultati = JdbcSimulato.proxy(ResultSet.class, (o, m, a) -> switch (m.getName()) {
            case "next" -> ++posizione[0] < 2;
            case "getInt" -> 42 - posizione[0];
            case "getString" -> "stato".equals(a[0]) ? "INVIATO" : "Richiesta " + posizione[0];
            case "getObject" -> INVIO.minusDays(posizione[0]);
            case "close" -> { chiusure.add("risultati"); yield null; }
            default -> throw new AssertionError(m.getName());
        });
        var statement = JdbcSimulato.proxy(PreparedStatement.class, (o, m, a) -> switch (m.getName()) {
            case "setInt" -> { parametri.put((Integer) a[0], a[1]); yield null; }
            case "executeQuery" -> risultati;
            case "close" -> { chiusure.add("statement"); yield null; }
            default -> throw new AssertionError(m.getName());
        });
        var connessione = JdbcSimulato.proxy(Connection.class, (o, m, a) -> switch (m.getName()) {
            case "prepareStatement" -> {
                String sql = (String) a[0];
                assertTrue(sql.contains("WHERE dipendente_id = ?"));
                assertTrue(sql.contains("ORDER BY data_invio DESC, id DESC"));
                assertFalse(sql.contains("contenuto_pdf"));
                yield statement;
            }
            case "close" -> { chiusure.add("connessione"); yield null; }
            default -> throw new AssertionError(m.getName());
        });
        var elenco = new RichiestaMalattiaRepository(() -> connessione).trovaPerDipendente(5);
        assertEquals(Map.of(1, 5), parametri);
        var inviato = it.disagili.turnogiusto.model.StatoCertificato.INVIATO;
        assertEquals(List.of(new RichiestaMalattiaRepository.Riepilogo(42, "Richiesta 0", INVIO, inviato),
                new RichiestaMalattiaRepository.Riepilogo(41, "Richiesta 1", INVIO.minusDays(1), inviato)), elenco);
        assertEquals(List.of("risultati", "statement", "connessione"), chiusure);
    }

    private RichiestaMalattia richiesta() {
        return new RichiestaMalattia(5, "Malattia", List.of(new CertificatoMalattia(
                INVIO.toLocalDate(), INVIO.toLocalDate().plusDays(2), "certificato.pdf", new byte[]{1, 2, 3})));
    }

    @Test
    void salvaEntrambeLeRighePrimaDelCommitECollegaIlDocumento() throws Exception {
        var db = new JdbcSimulato();
        var richiesta = richiesta();
        assertEquals(42, new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta, INVIO));
        assertEquals(List.of("apri", "auto:false", "richiesta", "certificato", "collega", "commit", "chiudi"), db.eventi);
        assertEquals(Map.of(1, 5, 2, "Malattia", 3, INVIO), db.parametriRichiesta);
        var documento = richiesta.certificati().getFirst();
        assertEquals(42, db.parametriDocumento.get(1));
        assertEquals(documento.dataInizio(), db.parametriDocumento.get(2));
        assertEquals(documento.dataFine(), db.parametriDocumento.get(3));
        assertEquals(documento.nomeFile(), db.parametriDocumento.get(4));
        assertArrayEquals(documento.contenutoPdf(), (byte[]) db.parametriDocumento.get(5));
        assertEquals(INVIO, db.parametriDocumento.get(6));
        assertEquals("INVIATO", db.parametriDocumento.get(7));
        assertNull(db.parametriDocumento.get(8));
        assertEquals(3, db.statementChiusi);
        assertTrue(db.risultatiChiusi);
    }

    @Test
    void erroreSulPdfRichiedeRollbackSenzaCommit() {
        var db = new JdbcSimulato();
        db.erroreDocumento = new SQLException("PDF non salvato");
        var errore = assertThrows(SQLException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO));
        assertSame(db.erroreDocumento, errore);
        assertEquals(List.of("apri", "auto:false", "richiesta", "certificato", "rollback", "chiudi"), db.eventi);
        assertEquals(2, db.statementChiusi);
    }

    @Test
    void erroreSulCollegamentoAnnullaAncheRichiestaEPdf() {
        var db = new JdbcSimulato();
        db.erroreCollegamento = new SQLException("collegamento non salvato");
        assertSame(db.erroreCollegamento, assertThrows(SQLException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO)));
        assertEquals(List.of("apri", "auto:false", "richiesta", "certificato", "collega", "rollback", "chiudi"), db.eventi);
    }

    @Test
    void conservaLErroreOriginaleSeFallisceAncheIlRollback() {
        var db = new JdbcSimulato();
        db.erroreDocumento = new SQLException("inserimento fallito");
        db.erroreRollback = new SQLException("rollback fallito");
        var errore = assertThrows(SQLException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO));
        assertSame(db.erroreDocumento, errore);
        assertArrayEquals(new Throwable[]{db.erroreRollback}, errore.getSuppressed());
        assertEquals("chiudi", db.eventi.getLast());
    }

    @Test
    void senzaChiaveGenerataNonInserisceIlPdf() {
        var db = new JdbcSimulato();
        db.chiavePresente = false;
        assertThrows(SQLException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO));
        assertEquals(List.of("apri", "auto:false", "richiesta", "rollback", "chiudi"), db.eventi);
        assertTrue(db.risultatiChiusi);
    }

    @Test
    void zeroRigheInseriteNelDocumentoCausaRollback() {
        var db = new JdbcSimulato();
        db.righeDocumento = 0;
        assertThrows(SQLException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO));
        assertTrue(db.eventi.contains("rollback"));
        assertFalse(db.eventi.contains("commit"));
    }

    @Test
    void erroreNelCommitVienePropagatoETentaRollback() {
        var db = new JdbcSimulato();
        db.erroreCommit = new SQLException("commit fallito");
        assertSame(db.erroreCommit, assertThrows(SQLException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO)));
        assertEquals(List.of("apri", "auto:false", "richiesta", "certificato", "collega", "commit", "rollback", "chiudi"), db.eventi);
    }

    @Test
    void datiMancantiOPiuCertificatiNonApronoLaConnessione() {
        var db = new JdbcSimulato();
        var repository = new RichiestaMalattiaRepository(db::apri);
        assertThrows(NullPointerException.class, () -> repository.salvaNuova(null, INVIO));
        assertThrows(NullPointerException.class, () -> repository.salvaNuova(richiesta(), null));
        var certificato = richiesta().certificati().getFirst();
        assertThrows(IllegalArgumentException.class, () -> repository.salvaNuova(
                new RichiestaMalattia(5, "Malattia", List.of(certificato, certificato)), INVIO));
        assertTrue(db.eventi.isEmpty());
    }

    @Test void bloccaNuovaRichiestaDuranteCertificatoAttivoAncheSeIniziaDomani() {
        var db = new JdbcSimulato();
        db.giornoCoperto = 0;
        var domani = INVIO.toLocalDate().plusDays(1);
        var nuova = new RichiestaMalattia(5, "Nuova", List.of(new CertificatoMalattia(
                domani, domani.plusDays(1), "nuovo.pdf", new byte[]{1})));
        var errore = assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(nuova, INVIO));
        assertTrue(errore.getMessage().contains("Prolunga"));
        assertEquals(List.of("dipendente", "periodi"), db.controlli);
        assertEquals(List.of("apri", "auto:false", "rollback", "chiudi"), db.eventi);
    }

    @Test void ancheUnSoloGiornoFuturoInComuneBloccaLInvio() {
        var db = new JdbcSimulato();
        db.giornoCoperto = 2;
        var errore = assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattiaRepository(db::apri).salvaNuova(richiesta(), INVIO));
        assertTrue(errore.getMessage().contains("sovrappone"));
        assertTrue(db.eventi.contains("rollback"));
    }

    // Simula un certificato di un giorno della richiesta 42. Nessun PDF viene letto.
    private static PreparedStatement controllo(String sql, Integer giorno, List<String> controlli) {
        boolean blocco = sql.startsWith("SELECT id FROM dipendente");
        assertTrue(sql.contains("FOR UPDATE"));
        var parametri = new HashMap<Integer, Object>();
        return JdbcSimulato.proxy(PreparedStatement.class, (p, m, a) -> switch (m.getName()) {
            case "setInt", "setObject" -> { parametri.put((Integer) a[0], a[1]); yield null; }
            case "executeQuery" -> {
                assertEquals(5, parametri.get(1));
                controlli.add(blocco ? "dipendente" : "periodi");
                if (!blocco) {
                    assertTrue(sql.contains("m.stato IN ('INVIATO', 'VALIDATO')"));
                    assertEquals(INVIO.toLocalDate(), parametri.get(2));
                    assertEquals(INVIO.toLocalDate().plusDays(2), parametri.get(3));
                }
                int[] indice = {0};
                yield JdbcSimulato.proxy(ResultSet.class, (r, metodo, valori) -> switch (metodo.getName()) {
                    case "next" -> indice[0]++ == 0 && (blocco || giorno != null);
                    case "getInt" -> 42;
                    case "getObject" -> INVIO.toLocalDate().plusDays(giorno);
                    case "close" -> null;
                    default -> throw new AssertionError(metodo.getName());
                });
            }
            case "close" -> null;
            default -> throw new AssertionError(m.getName());
        });
    }

    private static PreparedStatement periodoLibero() {
        return JdbcSimulato.proxy(PreparedStatement.class, (p, m, a) -> switch (m.getName()) {
            case "setObject", "close" -> null;
            case "executeQuery" -> JdbcSimulato.proxy(ResultSet.class, (r, metodo, valori) -> switch (metodo.getName()) {
                case "next" -> false;
                case "close" -> null;
                default -> throw new AssertionError(metodo.getName());
            });
            default -> throw new AssertionError(m.getName());
        });
    }

    /** Simula solo le operazioni JDBC necessarie; chiamate inattese fanno fallire il test. */
    private static class JdbcSimulato {
        Integer giornoCoperto;
        final List<String> controlli = new ArrayList<>();
        final List<String> eventi = new ArrayList<>();
        final Map<Integer, Object> parametriRichiesta = new HashMap<>();
        final Map<Integer, Object> parametriDocumento = new HashMap<>();
        SQLException erroreDocumento, erroreRollback, erroreCommit, erroreCollegamento;
        boolean chiavePresente = true, risultatiChiusi;
        int righeDocumento = 1, statementChiusi;

        Connection apri() {
            eventi.add("apri");
            return proxy(Connection.class, (oggetto, metodo, args) -> {
                switch (metodo.getName()) {
                    case "setAutoCommit": eventi.add("auto:" + args[0]); return null;
                    case "prepareStatement":
                        String sql = (String) args[0];
                        if (sql.contains(" AS conflitto")) return periodoLibero();
                        if (sql.startsWith("SELECT id FROM dipendente") || sql.startsWith("SELECT m.richiesta_id")) {
                            return controllo(sql, giornoCoperto, controlli);
                        }
                        if (sql.contains("INSERT INTO certificato_servizio")) {
                            return proxy(PreparedStatement.class, (o, m, a) -> switch (m.getName()) {
                                case "setInt" -> { assertEquals(42, a[1]); yield null; }
                                case "executeUpdate" -> {
                                    eventi.add("collega");
                                    if (erroreCollegamento != null) throw erroreCollegamento;
                                    yield 0;
                                }
                                case "close" -> { statementChiusi++; yield null; }
                                default -> throw new AssertionError(m.getName());
                            });
                        }
                        if (sql.contains("INSERT INTO richiesta_malattia")) {
                            assertEquals(Statement.RETURN_GENERATED_KEYS, args[1]);
                            return statement(true);
                        }
                        assertTrue(sql.contains("INSERT INTO certificato_malattia"));
                        return statement(false);
                    case "commit": eventi.add("commit"); if (erroreCommit != null) throw erroreCommit; return null;
                    case "rollback": eventi.add("rollback"); if (erroreRollback != null) throw erroreRollback; return null;
                    case "close": eventi.add("chiudi"); return null;
                    default: throw new AssertionError("Chiamata inattesa: " + metodo.getName());
                }
            });
        }

        PreparedStatement statement(boolean richiesta) {
            return proxy(PreparedStatement.class, (oggetto, metodo, args) -> {
                switch (metodo.getName()) {
                    case "setInt", "setString", "setObject", "setBytes":
                        (richiesta ? parametriRichiesta : parametriDocumento).put((Integer) args[0], args[1]);
                        return null;
                    case "executeUpdate":
                        eventi.add(richiesta ? "richiesta" : "certificato");
                        if (!richiesta && erroreDocumento != null) throw erroreDocumento;
                        return richiesta ? 1 : righeDocumento;
                    case "getGeneratedKeys": return proxy(ResultSet.class, (o, m, a) -> switch (m.getName()) {
                        case "next" -> chiavePresente;
                        case "getInt" -> 42;
                        case "close" -> { risultatiChiusi = true; yield null; }
                        default -> throw new AssertionError("ResultSet inatteso: " + m.getName());
                    });
                    case "close": statementChiusi++; return null;
                    default: throw new AssertionError("Statement inatteso: " + metodo.getName());
                }
            });
        }

        private static <T> T proxy(Class<T> tipo, java.lang.reflect.InvocationHandler comportamento) {
            return tipo.cast(Proxy.newProxyInstance(tipo.getClassLoader(), new Class<?>[]{tipo}, comportamento));
        }
    }
}
