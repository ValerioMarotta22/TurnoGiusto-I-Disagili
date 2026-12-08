package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.model.TipoAssenza;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Lettura comune per pianificazione, caposala e gestione delle richieste. */
public class AssenzaRepository {
    private final FornitoreConnessioni connessioni;

    public AssenzaRepository() { this(Database::getConnection); }

    public AssenzaRepository(FornitoreConnessioni connessioni) {
        this.connessioni = Objects.requireNonNull(connessioni);
    }

    public List<Assenza> trovaNelPeriodo(LocalDateTime inizio, LocalDateTime fine) throws SQLException {
        String sql = "SELECT * FROM assenza WHERE inizio < ? AND fine > ? ORDER BY dipendente_id, inizio";
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setTimestamp(1, Timestamp.valueOf(fine));
            s.setTimestamp(2, Timestamp.valueOf(inizio));
            List<Assenza> risultato = new ArrayList<>();
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) risultato.add(new Assenza(r.getInt("dipendente_id"),
                        r.getTimestamp("inizio").toLocalDateTime(), r.getTimestamp("fine").toLocalDateTime(),
                        TipoAssenza.valueOf(r.getString("tipo")), r.getInt("riferimento_id")));
            }
            return risultato;
        }
    }

    /** Usa la transazione del chiamante: esito della richiesta e assenza si salvano insieme. */
    public void inserisci(Connection c, Assenza assenza) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO assenza(dipendente_id, inizio, fine, tipo, riferimento_id) VALUES (?, ?, ?, ?, ?)
                """)) {
            s.setInt(1, assenza.dipendenteId());
            s.setTimestamp(2, Timestamp.valueOf(assenza.inizio()));
            s.setTimestamp(3, Timestamp.valueOf(assenza.fine()));
            s.setString(4, assenza.tipo().name());
            s.setInt(5, assenza.riferimentoId());
            s.executeUpdate();
        }
    }
}
