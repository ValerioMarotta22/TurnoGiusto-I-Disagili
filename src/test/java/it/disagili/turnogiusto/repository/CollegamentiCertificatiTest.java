package it.disagili.turnogiusto.repository;

import org.junit.jupiter.api.Test;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static it.disagili.turnogiusto.repository.CertificatiCaposalaRepositoryTest.proxy;

/** Non apre connessioni reali: documenta la regola del giorno iniziale e il filtro. */
class CollegamentiCertificatiTest {
    @Test void conservaLegamiSenzaGestireLaTransazioneDelChiamante() throws Exception {
        var query = new ArrayList<String>();
        var parametri = new ArrayList<Map<Integer,Object>>();
        var c = proxy(Connection.class,(o,m,a) -> {
            assertEquals("prepareStatement",m.getName()); // vieta commit, close e autoCommit
            query.add((String)a[0]);
            var valori = new HashMap<Integer,Object>(); parametri.add(valori);
            return proxy(PreparedStatement.class,(p,metodo,args) -> switch(metodo.getName()) {
                case "setInt", "setObject" -> { valori.put((Integer)args[0],args[1]); yield null; }
                case "executeUpdate" -> 0;
                case "close" -> null;
                default -> throw new AssertionError(metodo.getName());
            });
        });
        LocalDate lunedi = LocalDate.of(2026,12,7);
        CollegamentiCertificati.perRichiesta(c,42);
        CollegamentiCertificati.perSettimana(c,lunedi);
        assertEquals(Map.of(1,42),parametri.getFirst());
        assertEquals(Map.of(1,lunedi.atStartOfDay(),2,lunedi.plusWeeks(1).atStartOfDay()),parametri.getLast());
        for (String sql : query) {
            assertTrue(sql.contains("DATE(t.inizio) BETWEEN c.data_inizio AND c.data_fine"));
            assertTrue(sql.contains("ON DUPLICATE KEY UPDATE"));
            assertFalse(sql.contains("DELETE"));
        }
    }
}
