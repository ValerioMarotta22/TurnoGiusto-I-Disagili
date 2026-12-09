package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import org.junit.jupiter.api.Test;
import java.sql.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static it.disagili.turnogiusto.repository.CertificatiCaposalaRepositoryTest.proxy;
import static it.disagili.turnogiusto.repository.CertificatiCaposalaRepositoryTest.righe;

/** JDBC simulato: nessun database. Le query reali restano da verificare su MySQL. */
class ColleghiCaposalaRepositoryTest {
    private static final LocalDate DOMENICA = LocalDate.of(2026,12,13);
    @Test void leggeSoloIlServizioAutorizzatoConRuoliEOreDelPiano() throws Exception {
        var db = new Db();
        var colleghi = db.repository().colleghi("CODICE",5);
        assertEquals(1,colleghi.size());
        var collega = colleghi.getFirst();
        assertEquals(6,collega.dipendenteId()); assertEquals("Luca Rossi",collega.nome());
        assertEquals(Ruolo.CUOCO,collega.ruolo());
        assertEquals(DOMENICA.plusDays(1).atStartOfDay(),collega.fine());
        assertEquals(Map.of(1,DOMENICA,2,"CENA",3,5),db.parametri);
        assertTrue(db.sql.contains("DATE(t.inizio) = ? AND t.servizio = ? AND d.id <> ?"));
        assertTrue(db.sql.contains("SELECT DISTINCT"));
        assertTrue(db.sql.contains("a.turno_id = t.id"));
        assertTrue(db.sql.contains("t.ruolo"));
        assertEquals(List.of("autorizza","leggi","close"),db.eventi);
        assertThrows(UnsupportedOperationException.class, () -> colleghi.clear());
    }
    @Test void codiceNonAutorizzatoNonLeggeINomiDeiColleghi() {
        var db = new Db(); db.autorizzato = false;
        assertThrows(IllegalArgumentException.class,()->db.repository().colleghi("CODICE",5));
        assertNull(db.sql);
        assertEquals(List.of("autorizza","close"),db.eventi);
    }
    @Test void servizioSenzaAltriAssegnatiRestituisceElencoVuoto() throws Exception {
        var db = new Db(); db.vuoto = true;
        assertTrue(db.repository().colleghi("CODICE",5).isEmpty());
    }
    @Test void erroreSqlPropagatoEConnessioneChiusa() {
        var db = new Db(); db.errore = true;
        assertThrows(SQLException.class,()->db.repository().colleghi("CODICE",5));
        assertEquals("close", db.eventi.getLast());
    }
    static class Db {
        String sql;
        boolean autorizzato = true, vuoto, errore;
        Map<Integer,Object> parametri = new HashMap<>();
        List<String> eventi = new ArrayList<>();
        Connection connessione;
        GestioneCaposalaRepository repository() {
            connessione = proxy(Connection.class,(o,m,a)->switch(m.getName()) {
                case "prepareStatement" -> {
                    assertEquals(List.of("autorizza"),eventi);
                    sql = (String)a[0];
                    yield proxy(PreparedStatement.class,(p,metodo,args)->switch(metodo.getName()) {
                        case "setObject", "setInt", "setString" -> { parametri.put((Integer)args[0],args[1]); yield null; }
                        case "close" -> null;
                        case "executeQuery" -> {
                            eventi.add("leggi");
                            if (errore) throw new SQLException("Errore simulato");
                            yield righe(vuoto ? List.of() : List.of(Map.of("id",6,"nome","Luca Rossi","ruolo","CUOCO",
                                    "inizio",DOMENICA.atTime(17,0),"fine",DOMENICA.plusDays(1).atStartOfDay())));
                        }
                        default -> throw new AssertionError(metodo.getName());
                    });
                }
                case "close" -> { eventi.add("close"); yield null; }
                default -> throw new AssertionError(m.getName());
            });
            return new GestioneCaposalaRepository(()->connessione) {
                @Override public Optional<AccessoServizioCaposala> trovaAccesso(Connection c,String codice,int dipendente) {
                    assertSame(connessione,c); assertEquals("CODICE",codice); assertEquals(5,dipendente);
                    eventi.add("autorizza");
                    return autorizzato ? Optional.of(new AccessoServizioCaposala(codice,5,DOMENICA,Servizio.CENA)) : Optional.empty();
                }
            };
        }
    }
}
