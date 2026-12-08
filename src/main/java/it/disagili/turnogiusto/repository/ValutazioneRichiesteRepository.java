package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Letture del titolare e aggiornamento nella transazione gestita dal service US11. */
public class ValutazioneRichiesteRepository {
    private final FornitoreConnessioni connessioni;
    public ValutazioneRichiesteRepository() { this(Database::getConnection); }
    public ValutazioneRichiesteRepository(FornitoreConnessioni connessioni) { this.connessioni = connessioni; }

    public List<RichiestaAssenza> trovaTutte() throws SQLException {
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement(
                RichiestaAssenzaRepository.LETTURA + " ORDER BY (r.stato = 'IN_ATTESA') DESC, r.id DESC");
             ResultSet r = s.executeQuery()) {
            List<RichiestaAssenza> risultato = new ArrayList<>();
            while (r.next()) risultato.add(RichiestaAssenzaRepository.leggi(r));
            return risultato;
        }
    }

    /** Il blocco impedisce a due valutazioni contemporanee di approvare la stessa richiesta. */
    public Optional<RichiestaAssenza> bloccaPerId(Connection c, int id) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(
                RichiestaAssenzaRepository.LETTURA + " WHERE r.id = ? FOR UPDATE")) {
            s.setInt(1, id);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? Optional.of(RichiestaAssenzaRepository.leggi(r)) : Optional.empty();
            }
        }
    }

    public void aggiornaEsito(Connection c, int id, StatoRichiestaAssenza esito, String nota, int titolareId)
            throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE richiesta_assenza SET stato = ?, nota_valutazione = ?,
                    valutata_il = CURRENT_TIMESTAMP, valutata_da = ?
                WHERE id = ? AND stato = 'IN_ATTESA'
                """)) {
            s.setString(1, esito.name());
            s.setString(2, nota);
            s.setInt(3, titolareId);
            s.setInt(4, id);
            if (s.executeUpdate() != 1) throw new SQLException("La richiesta non è più in attesa.");
        }
    }
}
