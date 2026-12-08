package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.StatoCertificato;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * US15: letture del titolare sui certificati e salvataggio dell'esito.
 * Al titolare arrivano solo i certificati DA_VALIDARE e quelli gia' valutati: quelli appena inviati
 * o rimandati al dipendente non si leggono da qui.
 */
public class ValidazioneCertificatiRepository {

    /** Un certificato nell'elenco del titolare, senza il PDF. controllatoDa e' null se nessun caposala l'ha visto. */
    public record Voce(int id, int dipendenteId, String nomeDipendente, String titolo,
                       LocalDate dataInizio, LocalDate dataFine, String nomeFile, StatoCertificato stato,
                       String controllatoDa, String notaCaposala, String motivoRifiuto) {
    }

    public record Documento(String nomeFile, byte[] contenutoPdf) {
    }

    private static final String VISIBILI = "c.stato IN ('DA_VALIDARE', 'VALIDATO', 'RIFIUTATO')";

    private static final String LETTURA = """
            SELECT c.id, r.dipendente_id, CONCAT(d.nome, ' ', d.cognome) AS nome_dipendente, r.titolo,
                   c.data_inizio, c.data_fine, c.nome_file, c.stato,
                   CONCAT(k.nome, ' ', k.cognome) AS controllato_da, c.nota_caposala, c.motivo_rifiuto
            FROM certificato_malattia c
            JOIN richiesta_malattia r ON r.id = c.richiesta_id
            JOIN dipendente d ON d.id = r.dipendente_id
            LEFT JOIN dipendente k ON k.id = c.controllato_da
            """;

    private final FornitoreConnessioni connessioni;

    public ValidazioneCertificatiRepository() {
        this(Database::getConnection);
    }

    public ValidazioneCertificatiRepository(FornitoreConnessioni connessioni) {
        this.connessioni = Objects.requireNonNull(connessioni);
    }

    /** Prima quelli da validare, poi i gia' valutati, dal piu' recente. */
    public List<Voce> trovaPerIlTitolare() throws SQLException {
        String sql = LETTURA + " WHERE " + VISIBILI
                + " ORDER BY (c.stato = 'DA_VALIDARE') DESC, c.data_invio DESC, c.id DESC";
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement(sql);
             ResultSet r = s.executeQuery()) {
            List<Voce> risultato = new ArrayList<>();
            while (r.next()) risultato.add(leggi(r));
            return risultato;
        }
    }

    public Optional<Documento> trovaDocumento(int certificatoId) throws SQLException {
        String sql = "SELECT c.nome_file, c.contenuto_pdf FROM certificato_malattia c WHERE c.id = ? AND " + VISIBILI;
        try (Connection c = connessioni.apri(); PreparedStatement s = c.prepareStatement(sql)) {
            s.setInt(1, certificatoId);
            try (ResultSet r = s.executeQuery()) {
                return r.next()
                        ? Optional.of(new Documento(r.getString("nome_file"), r.getBytes("contenuto_pdf")))
                        : Optional.empty();
            }
        }
    }

    /** Blocca la riga fino alla fine della transazione: due valutazioni insieme si mettono in fila. */
    public Optional<Voce> blocca(Connection c, int certificatoId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement(LETTURA + " WHERE c.id = ? FOR UPDATE")) {
            s.setInt(1, certificatoId);
            try (ResultSet r = s.executeQuery()) {
                return r.next() ? Optional.of(leggi(r)) : Optional.empty();
            }
        }
    }

    public void aggiornaEsito(Connection c, int certificatoId, StatoCertificato esito, String motivoRifiuto,
                              int titolareId) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                UPDATE certificato_malattia
                SET stato = ?, motivo_rifiuto = ?, valutato_il = CURRENT_TIMESTAMP(6), valutato_da = ?
                WHERE id = ? AND stato = 'DA_VALIDARE'
                """)) {
            s.setString(1, esito.name());
            s.setString(2, motivoRifiuto);
            s.setInt(3, titolareId);
            s.setInt(4, certificatoId);
            if (s.executeUpdate() != 1) throw new SQLException("Il certificato non è più da validare.");
        }
    }

    private static Voce leggi(ResultSet r) throws SQLException {
        return new Voce(r.getInt("id"), r.getInt("dipendente_id"), r.getString("nome_dipendente"),
                r.getString("titolo"), r.getObject("data_inizio", LocalDate.class),
                r.getObject("data_fine", LocalDate.class), r.getString("nome_file"),
                StatoCertificato.valueOf(r.getString("stato")), r.getString("controllato_da"),
                r.getString("nota_caposala"), r.getString("motivo_rifiuto"));
    }
}
