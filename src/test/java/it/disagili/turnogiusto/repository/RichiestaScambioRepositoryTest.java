package it.disagili.turnogiusto.repository;

import org.junit.jupiter.api.Test;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Simula JDBC per provare la transazione senza aprire MySQL. */
class RichiestaScambioRepositoryTest {
    private final List<String> eventi = new ArrayList<>();
    private final Connection connessione = (Connection) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, metodo, argomenti) -> {
                eventi.add(metodo.getName());
                if (metodo.getName().equals("setAutoCommit")) assertEquals(false, argomenti[0]);
                return null;
            });
    private final RichiestaScambioRepository repository = new RichiestaScambioRepository(() -> connessione);

    @Test void commitSoloAllaFine() throws SQLException {
        repository.transazione(c -> {
            assertSame(connessione, c);
            eventi.add("decisione");
            return null;
        });
        assertEquals(List.of("setTransactionIsolation", "setAutoCommit", "decisione", "commit", "close"), eventi);
    }

    @Test void erroreSqlAnnullaTuttaLaTransazione() {
        assertThrows(SQLException.class, () -> repository.transazione(c -> {
            throw new SQLException("Errore di salvataggio");
        }));
        assertEquals(List.of("setTransactionIsolation", "setAutoCommit", "rollback", "close"), eventi);
    }

    @Test void ancheUnaSceltaNonPiuValidaAnnullaLaTransazione() {
        assertThrows(IllegalStateException.class, () -> repository.transazione(c -> {
            throw new IllegalStateException("Incarico cambiato");
        }));
        assertTrue(eventi.contains("rollback"));
        assertFalse(eventi.contains("commit"));
    }
}
