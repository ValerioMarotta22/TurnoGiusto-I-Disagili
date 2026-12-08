package it.disagili.turnogiusto.repository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import it.disagili.turnogiusto.model.Ruolo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Controlla lo schema condiviso nel MySQL usato dall'applicazione.
 */
@Tag("database")
class DatabaseTest {

    private static Connection connection;

    @BeforeAll
    static void connect() throws SQLException {
        connection = Database.getConnection();
    }

    @AfterAll
    static void disconnect() throws SQLException {
        if (connection != null) {
            connection.close();
        }
    }

    @Test
    void leTabelleDelloSchemaSonoPresenti() throws SQLException {
        Set<String> tabelle = new TreeSet<>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SHOW TABLES")) {
            while (rs.next()) {
                tabelle.add(rs.getString(1));
            }
        }
        Set<String> mancanti = new TreeSet<>(Set.of("richiesta_malattia", "certificato_malattia", "assegnazione_caposala", "assenza", "assegnazione_turno", "contratto", "dipendente", "disponibilita", "fabbisogno", "piano", "piano_festivo", "richiesta_assenza", "turno", "utente"));
        mancanti.removeAll(tabelle);
        // Le tabelle aggiunte da una US successiva non rendono errate quelle gia' presenti.
        assertTrue(mancanti.isEmpty(), "Tabelle mancanti: " + mancanti
                + ". Eseguire db/aggiorna-schema.ps1 senza eliminare il volume Docker.");
    }

    @Test
    void certificatiConStatiENoteCompatibiliConAntonio() throws SQLException {
        Set<String> attesi = new TreeSet<>();
        for (var stato : it.disagili.turnogiusto.model.StatoCertificato.values()) attesi.add(stato.name());
        assertEquals(attesi, valoriEnum("certificato_malattia", "stato"));
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT nota_caposala, contenuto_pdf FROM certificato_malattia LIMIT 0")) {
            assertEquals(2, rs.getMetaData().getColumnCount());
        }
    }

    /** Le colonne ENUM del database devono avere gli stessi valori dell'enum Java Ruolo. */
    @Test
    void iRuoliDelDatabaseCoincidonoConLEnumRuolo() throws SQLException {
        Set<String> attesi = new TreeSet<>();
        for (Ruolo r : Ruolo.values()) {
            attesi.add(r.name());
        }
        assertEquals(attesi, valoriEnum("dipendente", "ruolo"),
                "dipendente.ruolo non coincide con l'enum Ruolo: verificare le migrazioni senza cancellare dati");
        assertEquals(attesi, valoriEnum("fabbisogno", "ruolo"),
                "fabbisogno.ruolo non coincide con l'enum Ruolo: verificare le migrazioni senza cancellare dati");
    }

    private static Set<String> valoriEnum(String tabella, String colonna) throws SQLException {
        String sql = "SELECT COLUMN_TYPE FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, tabella);
            ps.setString(2, colonna);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next(), "Colonna non trovata: " + tabella + "." + colonna);
                // formato: enum('CUOCO','AIUTO_CUOCO',...)
                String tipo = rs.getString(1);
                String elenco = tipo.substring(tipo.indexOf('(') + 1, tipo.lastIndexOf(')'));
                Set<String> valori = new TreeSet<>();
                for (String v : elenco.split(",")) {
                    valori.add(v.trim().replace("'", ""));
                }
                return valori;
            }
        }
    }
}
