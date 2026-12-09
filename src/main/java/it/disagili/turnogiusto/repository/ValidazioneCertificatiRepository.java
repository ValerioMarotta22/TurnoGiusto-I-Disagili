package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.StatoCertificato;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * US15: letture del titolare sui certificati e salvataggio dell'esito.
 * Il titolare vede tutti i certificati, dal momento dell'invio: non aspetta il controllo del caposala,
 * che e' una nota in piu'. Quelli INVIATO aspettano la sua decisione.
 */
public class ValidazioneCertificatiRepository {

    /**
     * Un certificato nell'elenco del titolare, senza il PDF.
     * Il controllo del caposala (US23) e' fatto di commenti: controllatoDa elenca chi ha commentato e
     * notaCaposala ha un commento per riga ("11/01 pranzo - Anna Neri: testo"). Entrambi sono null
     * se nessun caposala ha commentato.
     */
    public record Voce(int id, int dipendenteId, String nomeDipendente, String titolo,
                       LocalDate dataInizio, LocalDate dataFine, String nomeFile, StatoCertificato stato,
                       String controllatoDa, String notaCaposala, String motivoRifiuto) {
    }

    public record Documento(String nomeFile, byte[] contenutoPdf) {
    }

    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("dd/MM");

    private static final String LETTURA = """
            SELECT c.id, r.dipendente_id, CONCAT(d.nome, ' ', d.cognome) AS nome_dipendente, r.titolo,
                   c.data_inizio, c.data_fine, c.nome_file, c.stato, c.motivo_rifiuto
            FROM certificato_malattia c
            JOIN richiesta_malattia r ON r.id = c.richiesta_id
            JOIN dipendente d ON d.id = r.dipendente_id
            """;

    private final FornitoreConnessioni connessioni;

    public ValidazioneCertificatiRepository() {
        this(Database::getConnection);
    }

    public ValidazioneCertificatiRepository(FornitoreConnessioni connessioni) {
        this.connessioni = Objects.requireNonNull(connessioni);
    }

    /** Prima quelli in attesa di decisione, poi i gia' valutati, dal piu' recente. */
    public List<Voce> trovaPerIlTitolare() throws SQLException {
        String sql = LETTURA + " ORDER BY (c.stato = 'INVIATO') DESC, c.data_invio DESC, c.id DESC";
        try (Connection c = connessioni.apri()) {
            List<Voce> risultato = new ArrayList<>();
            try (PreparedStatement s = c.prepareStatement(sql); ResultSet r = s.executeQuery()) {
                while (r.next()) risultato.add(leggi(r));
            }
            return conCommenti(c, risultato);
        }
    }

    /** Aggiunge a ogni certificato i commenti dei caposala (tabella commento_certificato di US23). */
    private static List<Voce> conCommenti(Connection c, List<Voce> voci) throws SQLException {
        if (voci.isEmpty()) return voci;
        String segnaposto = String.join(", ", java.util.Collections.nCopies(voci.size(), "?"));
        String sql = "SELECT m.certificato_id, CONCAT(d.nome, ' ', d.cognome) AS autore, m.giorno, m.servizio, m.testo"
                + " FROM commento_certificato m JOIN dipendente d ON d.id = m.autore_id"
                + " WHERE m.certificato_id IN (" + segnaposto + ") ORDER BY m.data_invio, m.id";
        Map<Integer, Set<String>> autori = new HashMap<>();
        Map<Integer, List<String>> righe = new HashMap<>();
        try (PreparedStatement s = c.prepareStatement(sql)) {
            for (int i = 0; i < voci.size(); i++) s.setInt(i + 1, voci.get(i).id());
            try (ResultSet r = s.executeQuery()) {
                while (r.next()) {
                    int id = r.getInt("certificato_id");
                    String autore = r.getString("autore");
                    String servizio = "PRANZO".equals(r.getString("servizio")) ? "pranzo" : "cena";
                    autori.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(autore);
                    righe.computeIfAbsent(id, k -> new ArrayList<>()).add("%s %s - %s: %s".formatted(
                            r.getObject("giorno", LocalDate.class).format(GIORNO), servizio, autore, r.getString("testo")));
                }
            }
        }
        List<Voce> risultato = new ArrayList<>();
        for (Voce v : voci) {
            risultato.add(!righe.containsKey(v.id()) ? v : new Voce(v.id(), v.dipendenteId(), v.nomeDipendente(),
                    v.titolo(), v.dataInizio(), v.dataFine(), v.nomeFile(), v.stato(),
                    String.join(", ", autori.get(v.id())), String.join("\n", righe.get(v.id())), v.motivoRifiuto()));
        }
        return risultato;
    }

    public Optional<Documento> trovaDocumento(int certificatoId) throws SQLException {
        String sql = "SELECT c.nome_file, c.contenuto_pdf FROM certificato_malattia c WHERE c.id = ?";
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
                WHERE id = ? AND stato = 'INVIATO'
                """)) {
            s.setString(1, esito.name());
            s.setString(2, motivoRifiuto);
            s.setInt(3, titolareId);
            s.setInt(4, certificatoId);
            if (s.executeUpdate() != 1) throw new SQLException("Il certificato ha già una decisione.");
        }
    }

    private static Voce leggi(ResultSet r) throws SQLException {
        return new Voce(r.getInt("id"), r.getInt("dipendente_id"), r.getString("nome_dipendente"),
                r.getString("titolo"), r.getObject("data_inizio", LocalDate.class),
                r.getObject("data_fine", LocalDate.class), r.getString("nome_file"),
                StatoCertificato.valueOf(r.getString("stato")), null, null, r.getString("motivo_rifiuto"));
    }
}
