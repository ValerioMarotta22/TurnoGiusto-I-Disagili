package it.disagili.turnogiusto.repository;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;

/**
 * Conserva i servizi interessati dal certificato nella transazione del chiamante.
 * Il legame usa giorno e servizio, non gli ID dei turni che cambiano al risalvataggio.
 * Non cancella mai i collegamenti: sostituire il dipendente malato non deve far
 * sparire la documentazione dal servizio. La cena resta del giorno iniziale.
 */
final class CollegamentiCertificati {
    private CollegamentiCertificati() { }

    private static final String SQL = """
            INSERT INTO certificato_servizio (certificato_id, giorno, servizio)
            SELECT DISTINCT c.id, DATE(t.inizio), t.servizio
            FROM certificato_malattia c
            JOIN richiesta_malattia r ON r.id = c.richiesta_id
            JOIN assegnazione_turno a ON a.dipendente_id = r.dipendente_id
            JOIN turno t ON t.id = a.turno_id
            WHERE DATE(t.inizio) BETWEEN c.data_inizio AND c.data_fine
            """;
    private static final String DUPLICATI = """
            ON DUPLICATE KEY UPDATE certificato_id = certificato_servizio.certificato_id
            """;

    static void perRichiesta(Connection connessione, int richiestaId) throws SQLException {
        try (var s = connessione.prepareStatement(SQL + " AND r.id = ?\n" + DUPLICATI)) {
            s.setInt(1, richiestaId);
            s.executeUpdate();
        }
    }

    static void perSettimana(Connection connessione, LocalDate lunedi) throws SQLException {
        try (var s = connessione.prepareStatement(SQL
                + " AND t.inizio >= ? AND t.inizio < ?\n" + DUPLICATI)) {
            s.setObject(1, lunedi.atStartOfDay());
            s.setObject(2, lunedi.plusWeeks(1).atStartOfDay());
            s.executeUpdate();
        }
    }
}
