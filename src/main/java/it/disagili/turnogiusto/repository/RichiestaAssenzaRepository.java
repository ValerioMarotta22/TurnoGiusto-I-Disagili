package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** JDBC delle richieste ferie/permessi; non gestisce i certificati medici. */
public class RichiestaAssenzaRepository {
    protected final FornitoreConnessioni connessioni;
    static final String LETTURA = """
            SELECT r.*, CONCAT(d.nome, ' ', d.cognome) AS nome_dipendente
            FROM richiesta_assenza r JOIN dipendente d ON d.id = r.dipendente_id
            """;

    public RichiestaAssenzaRepository() { this(Database::getConnection); }
    public RichiestaAssenzaRepository(FornitoreConnessioni connessioni) {
        this.connessioni = Objects.requireNonNull(connessioni);
    }

    public int inserisci(RichiestaAssenza richiesta) throws SQLException {
        return salva(richiesta, false);
    }

    // Anche il reinvio di una richiesta rifiutata deve ripetere i controlli.
    // Verifica e scrittura restano nella stessa transazione fino al commit.
    private int salva(RichiestaAssenza richiesta, boolean modifica) throws SQLException {
        try (Connection c = connessioni.apri()) {
            c.setAutoCommit(false);
            try {
                ConflittiRichieste.assenza(c, richiesta, java.time.LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")));
                int risultato = modifica ? aggiorna(c, richiesta) : inserisci(c, richiesta);
                c.commit();
                return risultato;
            } catch (SQLException | RuntimeException errore) {
                try { c.rollback(); } catch (SQLException causa) { errore.addSuppressed(causa); }
                throw errore;
            }
        }
    }

    private int inserisci(Connection c, RichiestaAssenza richiesta) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO richiesta_assenza(dipendente_id, tipo, inizio, fine, motivo)
                VALUES (?, ?, ?, ?, ?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, richiesta.dipendenteId());
            s.setString(2, richiesta.tipo().name());
            s.setTimestamp(3, Timestamp.valueOf(richiesta.inizio()));
            s.setTimestamp(4, Timestamp.valueOf(richiesta.fine()));
            s.setString(5, richiesta.motivo());
            s.executeUpdate();
            try (ResultSet chiavi = s.getGeneratedKeys()) {
                if (!chiavi.next()) throw new SQLException("ID richiesta non generato.");
                return chiavi.getInt(1);
            }
        }
    }

    public List<RichiestaAssenza> trovaPerDipendente(int dipendenteId) throws SQLException {
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement(
                LETTURA + " WHERE r.dipendente_id = ? ORDER BY r.id DESC")) {
            s.setInt(1, dipendenteId);
            List<RichiestaAssenza> risultato = new ArrayList<>();
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) risultato.add(leggi(r));
            }
            return risultato;
        }
    }

    public Optional<RichiestaAssenza> trovaPerId(int id, int dipendenteId) throws SQLException {
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement(
                LETTURA + " WHERE r.id = ? AND r.dipendente_id = ?")) {
            s.setInt(1, id);
            s.setInt(2, dipendenteId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? Optional.of(leggi(r)) : Optional.empty();
            }
        }
    }

    /** Il controllo nello stesso UPDATE protegge anche da un'approvazione arrivata nel frattempo. */
    public boolean modificaSeNonApprovata(RichiestaAssenza richiesta) throws SQLException {
        return salva(richiesta, true) == 1;
    }

    private int aggiorna(Connection c, RichiestaAssenza richiesta) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE richiesta_assenza SET inizio = ?, fine = ?, motivo = ?, stato = 'IN_ATTESA',
                    nota_valutazione = '', valutata_il = NULL, valutata_da = NULL
                WHERE id = ? AND dipendente_id = ? AND stato IN ('IN_ATTESA', 'RIFIUTATA')
                """)) {
            s.setTimestamp(1, Timestamp.valueOf(richiesta.inizio()));
            s.setTimestamp(2, Timestamp.valueOf(richiesta.fine()));
            s.setString(3, richiesta.motivo());
            s.setInt(4, richiesta.id());
            s.setInt(5, richiesta.dipendenteId());
            return s.executeUpdate();
        }
    }

    /** Solo una richiesta propria non ancora approvata puo essere eliminata. */
    public boolean eliminaSeNonApprovata(int id, int dipendenteId) throws SQLException {
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement("""
                DELETE FROM richiesta_assenza
                WHERE id = ? AND dipendente_id = ? AND stato IN ('IN_ATTESA', 'RIFIUTATA')
                """)) {
            s.setInt(1, id);
            s.setInt(2, dipendenteId);
            return s.executeUpdate() == 1;
        }
    }

    static RichiestaAssenza leggi(ResultSet r) throws SQLException {
        return new RichiestaAssenza(r.getInt("id"), r.getInt("dipendente_id"),
                r.getString("nome_dipendente"), TipoAssenza.valueOf(r.getString("tipo")),
                r.getTimestamp("inizio").toLocalDateTime(), r.getTimestamp("fine").toLocalDateTime(),
                r.getString("motivo"), StatoRichiestaAssenza.valueOf(r.getString("stato")),
                r.getString("nota_valutazione"));
    }
}
