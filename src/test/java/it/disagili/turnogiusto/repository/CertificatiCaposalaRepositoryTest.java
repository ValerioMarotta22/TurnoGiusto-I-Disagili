package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import org.junit.jupiter.api.Test;
import java.lang.reflect.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Protocollo JDBC simulato: verifica filtri, lock e transazione, non il motore MySQL. */
class CertificatiCaposalaRepositoryTest {
    static final LocalDate GIORNO = LocalDate.of(2026, 12, 10);
    static final Clock ORA = Clock.fixed(Instant.parse("2026-12-09T10:00:00Z"), ZoneId.of("Europe/Rome"));

    @Test void aggiungeNotaConAutoreServizioEOraSenzaCambiareStato() throws Exception {
        var db = new Db();
        db.repo().aggiungiCommento("CODICE", 5, 42, "  Documento leggibile  ");
        assertEquals(List.of("auto:false", "autorizza", "incarico", "stato", "legame", "autorizza", "inserisci", "commit", "close"), db.eventi);
        assertEquals(Map.of(1,42, 2,5, 3,GIORNO, 4,"CENA", 5,"Documento leggibile",
                6,LocalDateTime.now(ORA)), db.inserimento);
        assertTrue(db.sql.stream().noneMatch(s -> s.startsWith("UPDATE ") || s.startsWith("DELETE ")));
    }

    @Test void dueInviiAggiungonoDueCommentiSenzaSovrascrivere() throws Exception {
        var db = new Db();
        db.repo().aggiungiCommento("CODICE", 5, 42, "Prima nota");
        db.repo().aggiungiCommento("CODICE", 5, 42, "Seconda nota");
        assertEquals(2, Collections.frequency(db.eventi, "inserisci"));
        assertEquals(2, Collections.frequency(db.eventi, "commit"));
    }

    @Test void validatoORifiutatoNonAmmettonoCommenti() {
        for (String stato : List.of("VALIDATO", "RIFIUTATO")) {
            var db = new Db(); db.stato = stato;
            assertThrows(IllegalArgumentException.class, () -> db.repo().aggiungiCommento("CODICE",5,42,"Nota"));
            assertTrue(db.eventi.contains("stato"));
            assertTrue(db.eventi.contains("rollback"));
            assertFalse(db.eventi.contains("inserisci"));
            assertFalse(db.eventi.contains("commit"));
        }
    }

    @Test void incaricoRevocatoCodiceScadutoODocumentoEstraneoNonScrivono() {
        for (String caso : List.of("revocato", "scaduto", "estraneo", "inesistente")) {
            var db = new Db(); db.caso = caso;
            assertThrows(IllegalArgumentException.class, () -> db.repo().aggiungiCommento("CODICE",5,42,"Nota"));
            assertFalse(db.eventi.contains("inserisci"));
            assertFalse(db.eventi.contains("commit"));
            assertTrue(db.eventi.contains("rollback"));
        }
    }

    @Test void erroreInserimentoAnnullaLaTransazione() {
        var db = new Db(); db.caso = "sql";
        assertThrows(SQLException.class, () -> db.repo().aggiungiCommento("CODICE",5,42,"Nota"));
        assertFalse(db.eventi.contains("commit"));
        assertEquals(List.of("rollback", "close"), db.eventi.subList(db.eventi.size()-2, db.eventi.size()));
    }

    @Test void testoVuotoOTroppoLungoNonApreIlDatabase() {
        var db = new Db();
        for (String testo : new String[]{null, "  ", "x".repeat(2001)})
            assertThrows(IllegalArgumentException.class, () -> db.repo().aggiungiCommento("CODICE",5,42,testo));
        assertTrue(db.eventi.isEmpty());
    }

    @Test void elencoNonLeggePdfEFiltroRifiutatiEServizioSonoNelDatabase() throws Exception {
        var db = new Db();
        var righe = db.repo().elenco("CODICE",5);
        assertEquals(1, righe.size());
        assertEquals("Anna Rossi", righe.getFirst().dipendente());
        assertFalse(db.sql.getFirst().contains("contenuto_pdf"));
        assertTrue(db.sql.getFirst().contains("c.stato <> 'RIFIUTATO'"));
        assertTrue(db.sql.getFirst().contains("cs.giorno = ? AND cs.servizio = ?"));
        assertEquals(Map.of(1,GIORNO,2,"CENA"), db.ultimiParametri);
    }

    @Test void dettaglioValidatoMostraNoteDiAltriServiziMaNonPermetteScrittura() throws Exception {
        var db = new Db(); db.stato = "VALIDATO";
        var dettaglio = db.repo().dettaglio("CODICE",5,42);
        assertFalse(dettaglio.commentabile());
        assertEquals(2, dettaglio.commenti().size());
        assertEquals(List.of(5,6), dettaglio.commenti().stream().map(c -> c.autoreId()).toList());
        assertEquals(GIORNO.minusDays(1), dettaglio.commenti().getLast().giorno());
        assertEquals(Servizio.PRANZO, dettaglio.commenti().getLast().servizio());
        byte[] copia = dettaglio.pdf(); copia[0] = 99;
        assertEquals(1, dettaglio.pdf()[0]);
        assertThrows(UnsupportedOperationException.class, () -> dettaglio.commenti().clear());
    }

    @Test void letturaConCodiceAltruiNonInterrogaDocumenti() {
        var db = new Db(); db.caso = "revocato";
        assertThrows(IllegalArgumentException.class, () -> db.repo().elenco("CODICE",5));
        assertThrows(IllegalArgumentException.class, () -> db.repo().dettaglio("CODICE",5,42));
        assertTrue(db.sql.isEmpty());
    }

    private static class Db {
        final List<String> eventi = new ArrayList<>(), sql = new ArrayList<>();
        Map<Integer,Object> inserimento, ultimiParametri;
        String stato = "INVIATO", caso = "";
        int autorizzazioni;
        CertificatiCaposalaRepository repo() {
            var accessi = new GestioneCaposalaRepository(() -> { throw new AssertionError("Connessione separata"); }) {
                @Override public Optional<AccessoServizioCaposala> trovaAccesso(Connection c, String codice, int id) {
                    assertEquals("CODICE", codice); assertEquals(5,id);
                    eventi.add("autorizza"); autorizzazioni++;
                    if (caso.equals("revocato") || caso.equals("scaduto") && autorizzazioni == 2) return Optional.empty();
                    return Optional.of(new AccessoServizioCaposala(codice,id,GIORNO,Servizio.CENA));
                }
                @Override void bloccaIncarico(Connection c, int id, LocalDate giorno, Servizio servizio) {
                    assertEquals(5,id); assertEquals(GIORNO,giorno); assertEquals(Servizio.CENA,servizio);
                    eventi.add("incarico");
                }
            };
            return new CertificatiCaposalaRepository(this::connessione, accessi, ORA);
        }
        Connection connessione() {
            return proxy(Connection.class,(o,m,a) -> switch (m.getName()) {
                case "setAutoCommit" -> { eventi.add("auto:"+a[0]); yield null; }
                case "commit", "rollback", "close" -> { eventi.add(m.getName()); yield null; }
                case "prepareStatement" -> statement((String)a[0]);
                default -> throw new AssertionError(m.getName());
            });
        }
        PreparedStatement statement(String query) {
            sql.add(query);
            var parametri = new HashMap<Integer,Object>();
            return proxy(PreparedStatement.class,(o,m,a) -> switch(m.getName()) {
                case "setInt", "setString", "setObject" -> { parametri.put((Integer)a[0],a[1]); yield null; }
                case "close" -> null;
                case "executeUpdate" -> {
                    assertTrue(query.contains("INSERT INTO commento_certificato"));
                    eventi.add("inserisci"); inserimento = parametri;
                    if (caso.equals("sql")) throw new SQLException("Simulato");
                    yield 1;
                }
                case "executeQuery" -> {
                    ultimiParametri = parametri;
                    if (query.startsWith("SELECT stato")) {
                        assertTrue(query.contains("FOR UPDATE")); eventi.add("stato");
                        yield righe(caso.equals("inesistente") ? List.of() : List.of(Map.of("stato",stato)));
                    }
                    if (query.startsWith("SELECT certificato_id")) {
                        assertTrue(query.contains("FOR SHARE")); eventi.add("legame");
                        yield righe(caso.equals("estraneo") ? List.of() : List.of(Map.of("certificato_id",42)));
                    }
                    if (query.contains("FROM commento_certificato")) {
                        assertEquals(Map.of(1,42),parametri);
                        yield righe(List.of(commento(5,GIORNO,"CENA"), commento(6,GIORNO.minusDays(1),"PRANZO")));
                    }
                    var r = new HashMap<String,Object>();
                    r.put("id",42); r.put("dipendente","Anna Rossi"); r.put("titolo","Certificato");
                    r.put("data_inizio",GIORNO.minusDays(1)); r.put("data_fine",GIORNO);
                    r.put("nome_file","certificato.pdf"); r.put("contenuto_pdf",new byte[]{1,2}); r.put("stato",stato);
                    yield righe(List.of(r));
                }
                default -> throw new AssertionError(m.getName());
            });
        }
        Map<String,Object> commento(int id, LocalDate giorno, String servizio) {
            return Map.of("autore_id",id,"autore","Caposala "+id,"giorno",giorno,"servizio",servizio,
                    "data_invio",LocalDateTime.now(ORA),"testo","Nota "+id);
        }
    }
    static ResultSet righe(List<Map<String,Object>> righe) {
        int[] posizione = {-1};
        return proxy(ResultSet.class,(o,m,a) -> switch(m.getName()) {
            case "next" -> ++posizione[0] < righe.size();
            case "getString", "getInt", "getObject", "getBytes" -> righe.get(posizione[0]).get(a[0]);
            case "close" -> null;
            default -> throw new AssertionError(m.getName());
        });
    }
    @SuppressWarnings("unchecked")
    static <T> T proxy(Class<T> tipo, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(tipo.getClassLoader(),new Class<?>[]{tipo},handler);
    }
}
