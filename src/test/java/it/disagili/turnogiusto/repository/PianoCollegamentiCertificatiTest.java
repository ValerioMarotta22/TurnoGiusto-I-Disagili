package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.PianoSettimanale;
import org.junit.jupiter.api.Test;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static it.disagili.turnogiusto.repository.CertificatiCaposalaRepositoryTest.proxy;

/** Controlla l'ordine nella transazione: i vecchi servizi vanno ricordati prima del DELETE. */
class PianoCollegamentiCertificatiTest {
    @Test void collegaPrimaDellaSostituzioneEDopoIlNuovoPiano() throws Exception {
        var db = new Db();
        db.salva();
        assertEquals(List.of("auto:false","collega","elimina","piano","collega","commit","auto:true","close"), db.eventi);
    }
    @Test void erroreNelSecondoCollegamentoAnnullaAncheLaSostituzione() {
        var db = new Db(); db.fallisci = true;
        assertThrows(SQLException.class, db::salva);
        assertEquals(List.of("auto:false","collega","elimina","piano","collega","rollback","auto:true","close"), db.eventi);
    }
    static class Db {
        List<String> eventi = new ArrayList<>();
        boolean fallisci;
        int collegamenti;
        void salva() throws SQLException {
            var c = proxy(Connection.class,(o,m,a) -> switch(m.getName()) {
                case "getAutoCommit" -> true;
                case "setAutoCommit" -> { eventi.add("auto:"+a[0]); yield null; }
                case "commit", "rollback", "close" -> { eventi.add(m.getName()); yield null; }
                case "prepareStatement" -> statement((String)a[0]);
                default -> throw new AssertionError(m.getName());
            });
            new PianoRepository(() -> c).salva(new PianoSettimanale(LocalDate.of(2026,12,7),List.of()),Set.of());
        }
        PreparedStatement statement(String sql) {
            return proxy(PreparedStatement.class,(o,m,a) -> switch(m.getName()) {
                case "setObject", "close", "addBatch" -> null;
                case "executeBatch" -> new int[0];
                case "executeUpdate" -> {
                    if (sql.contains("INSERT INTO certificato_servizio")) {
                        eventi.add("collega");
                        if (++collegamenti == 2 && fallisci) throw new SQLException("Errore simulato");
                    } else if (sql.startsWith("DELETE FROM piano")) eventi.add("elimina");
                    else if (sql.startsWith("INSERT INTO piano ")) eventi.add("piano");
                    else throw new AssertionError(sql);
                    yield 1;
                }
                case "getGeneratedKeys" -> proxy(ResultSet.class,(r,metodo,args) -> switch(metodo.getName()) {
                    case "next" -> true;
                    case "getInt" -> 123;
                    case "close" -> null;
                    default -> throw new AssertionError(metodo.getName());
                });
                default -> throw new AssertionError(m.getName());
            });
        }
    }
}
