package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** US21. Sola lettura di piani salvati, anagrafiche e contratti. */
public class ConsuntivoRepository {

    /** Un posto assegnato nel piano, con i minuti coperti da ferie, permesso o malattia. */
    public record TurnoAssegnato(int dipendenteId, LocalDateTime inizio, LocalDateTime fine, long minutiAssenza) { }

    public record Dati(List<Dipendente> dipendenti, List<Contratto> contratti, List<TurnoAssegnato> turni,
                       List<Assenza> ferieEPermessi) { }

    private final FornitoreConnessioni connessioni;

    public ConsuntivoRepository() {
        this(Database::getConnection);
    }

    public ConsuntivoRepository(FornitoreConnessioni connessioni) {
        this.connessioni = Objects.requireNonNull(connessioni);
    }

    /** Turni che iniziano tra le due date, la seconda esclusa. */
    public Dati leggi(LocalDate dal, LocalDate alEscluso) throws SQLException {
        var dipendenti = new ArrayList<Dipendente>();
        var contratti = new ArrayList<Contratto>();
        var turni = new ArrayList<TurnoAssegnato>();
        var assenze = new ArrayList<Assenza>();
        try (var c = connessioni.apri()) {
            // Le letture devono fotografare lo stesso momento.
            c.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
            c.setAutoCommit(false);
            try (var s = c.prepareStatement("SELECT id, nome, cognome, ruolo FROM dipendente ORDER BY cognome, nome, id");
                 var r = s.executeQuery()) {
                while (r.next()) {
                    dipendenti.add(new Dipendente(r.getInt("id"), r.getString("nome"), r.getString("cognome"),
                            Ruolo.valueOf(r.getString("ruolo")), null));
                }
            }
            try (var s = c.prepareStatement("SELECT * FROM contratto ORDER BY dipendente_id, data_inizio, id");
                 var r = s.executeQuery()) {
                while (r.next()) {
                    contratti.add(new Contratto(r.getInt("id"), r.getInt("dipendente_id"),
                            TipoContratto.valueOf(r.getString("tipo")), r.getInt("ore_settimanali"),
                            r.getBigDecimal("costo_orario"), r.getObject("data_inizio", LocalDate.class),
                            r.getObject("data_fine", LocalDate.class)));
                }
            }
            try (var s = c.prepareStatement("""
                    SELECT a.dipendente_id, t.inizio, t.fine,
                           (SELECT COALESCE(SUM(TIMESTAMPDIFF(MINUTE, GREATEST(x.inizio, t.inizio),
                                                              LEAST(x.fine, t.fine))), 0)
                            FROM assenza x WHERE x.dipendente_id = a.dipendente_id
                                  AND x.inizio < t.fine AND x.fine > t.inizio) minuti_assenza
                    FROM turno t JOIN assegnazione_turno a ON a.turno_id = t.id
                    WHERE t.inizio >= ? AND t.inizio < ?
                    ORDER BY a.dipendente_id, t.inizio, t.id
                    """)) {
                s.setObject(1, dal.atStartOfDay());
                s.setObject(2, alEscluso.atStartOfDay());
                try (var r = s.executeQuery()) {
                    while (r.next()) {
                        turni.add(new TurnoAssegnato(r.getInt("dipendente_id"),
                                r.getObject("inizio", LocalDateTime.class), r.getObject("fine", LocalDateTime.class),
                                r.getLong("minuti_assenza")));
                    }
                }
            }
            // Tutte, dall'inizio: il saldo di oggi dipende da quanto è già stato goduto.
            try (var s = c.prepareStatement("""
                    SELECT dipendente_id, inizio, fine, tipo, riferimento_id FROM assenza
                    WHERE tipo IN ('FERIE', 'PERMESSO') AND inizio < ? ORDER BY dipendente_id, inizio
                    """)) {
                s.setObject(1, alEscluso.atStartOfDay());
                try (var r = s.executeQuery()) {
                    while (r.next()) {
                        assenze.add(new Assenza(r.getInt("dipendente_id"),
                                r.getObject("inizio", LocalDateTime.class), r.getObject("fine", LocalDateTime.class),
                                TipoAssenza.valueOf(r.getString("tipo")), r.getInt("riferimento_id")));
                    }
                }
            }
            c.commit();
        }
        return new Dati(dipendenti, contratti, turni, assenze);
    }
}
