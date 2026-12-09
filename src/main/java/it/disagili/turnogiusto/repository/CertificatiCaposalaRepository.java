package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.AccessoServizioCaposala;
import it.disagili.turnogiusto.model.Servizio;
import java.sql.*;
import java.time.*;
import java.util.*;

/**
 * Consultazione US23 e soli commenti. Non modifica mai lo stato US15 del certificato.
 * Ogni operazione verifica di nuovo codice, proprietario e incarico corrente.
 * Tutte le note del documento sono visibili ai caposala dei servizi collegati.
 */
public class CertificatiCaposalaRepository {
    public record Riepilogo(int id, String dipendente, String titolo, LocalDate inizio, LocalDate fine) { }
    public record Commento(int autoreId, String autore, LocalDate giorno, Servizio servizio,
                           LocalDateTime inviato, String testo) { }
    public record Dettaglio(Riepilogo riepilogo, String nomeFile, byte[] pdf,
                            boolean commentabile, List<Commento> commenti) {
        public Dettaglio {
            pdf = pdf.clone();
            commenti = List.copyOf(commenti);
        }
        @Override public byte[] pdf() { return pdf.clone(); }
    }

    private final FornitoreConnessioni connessioni;
    private final GestioneCaposalaRepository accessi;
    private final Clock orologio;

    public CertificatiCaposalaRepository() {
        this(Database::getConnection, new GestioneCaposalaRepository(), Clock.system(ZoneId.of("Europe/Rome")));
    }
    public CertificatiCaposalaRepository(FornitoreConnessioni connessioni,
                                       GestioneCaposalaRepository accessi, Clock orologio) {
        this.connessioni = Objects.requireNonNull(connessioni);
        this.accessi = Objects.requireNonNull(accessi);
        this.orologio = Objects.requireNonNull(orologio).withZone(ZoneId.of("Europe/Rome"));
    }

    private AccessoServizioCaposala autorizza(Connection c, String codice, int dipendente) throws SQLException {
        return accessi.trovaAccesso(c, codice, dipendente).orElseThrow(() ->
                new IllegalArgumentException("Codice scaduto oppure incarico non disponibile."));
    }

    private static final String DOCUMENTI = """
            FROM certificato_malattia c
            JOIN richiesta_malattia r ON r.id = c.richiesta_id
            JOIN dipendente d ON d.id = r.dipendente_id
            JOIN certificato_servizio cs ON cs.certificato_id = c.id
            WHERE cs.giorno = ? AND cs.servizio = ? AND c.stato <> 'RIFIUTATO'
            """;
    private static final String CAMPI = """
            SELECT c.id, CONCAT(d.nome, ' ', d.cognome) AS dipendente,
                   r.titolo, c.data_inizio, c.data_fine
            """;

    /** Elenco leggero: non legge i PDF, non espone stati alla schermata. */
    public List<Riepilogo> elenco(String codice, int dipendente) throws SQLException {
        try (var c = connessioni.apri()) {
            var accesso = autorizza(c, codice, dipendente);
            try (var s = c.prepareStatement(CAMPI + DOCUMENTI + " ORDER BY c.data_invio DESC, c.id DESC")) {
                servizio(s, accesso);
                var lista = new ArrayList<Riepilogo>();
                try (var rs = s.executeQuery()) { while (rs.next()) lista.add(riepilogo(rs)); }
                return List.copyOf(lista);
            }
        }
    }

    /** Il filtro per servizio vale anche per un ID di documento digitato/manomesso. */
    public Dettaglio dettaglio(String codice, int dipendente, int certificato) throws SQLException {
        if (certificato <= 0) throw new IllegalArgumentException("Seleziona un certificato.");
        try (var c = connessioni.apri()) {
            var accesso = autorizza(c, codice, dipendente);
            String sql = CAMPI.stripTrailing() + ", c.nome_file, c.contenuto_pdf, c.stato\n"
                    + DOCUMENTI + " AND c.id = ?";
            try (var s = c.prepareStatement(sql)) {
                servizio(s, accesso);
                s.setInt(3, certificato);
                try (var rs = s.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("Certificato non disponibile per questo servizio.");
                    return new Dettaglio(riepilogo(rs), rs.getString("nome_file"), rs.getBytes("contenuto_pdf"),
                            !"VALIDATO".equals(rs.getString("stato")), commenti(c, certificato));
                }
            }
        }
    }

    /**
     * Lock sul certificato: un UPDATE di US15 e questo inserimento sono serializzati.
     * Se US15 ha gia confermato VALIDATO, la lettura corrente rifiuta il commento.
     * Il testo e facoltativo per consultare; premere Aggiungi richiede invece testo.
     */
    public void aggiungiCommento(String codice, int dipendente, int certificato, String testo) throws SQLException {
        if (certificato <= 0) throw new IllegalArgumentException("Seleziona un certificato.");
        if (testo == null || testo.isBlank()) throw new IllegalArgumentException("Scrivi un commento prima di inviarlo.");
        String nota = testo.strip();
        if (nota.codePointCount(0, nota.length()) > 2000)
            throw new IllegalArgumentException("Il commento puo contenere al massimo 2000 caratteri.");
        try (var c = connessioni.apri()) {
            c.setAutoCommit(false);
            try {
                // Prima autorizziamo e blocchiamo l'incarico: la rimozione dal piano
                // deve attendere la conclusione della scrittura del commento.
                var accesso = autorizza(c, codice, dipendente);
                accessi.bloccaIncarico(c, dipendente, accesso.giorno(), accesso.servizio());
                try (var s = c.prepareStatement("SELECT stato FROM certificato_malattia WHERE id = ? FOR UPDATE")) {
                    s.setInt(1, certificato);
                    try (var rs = s.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException("Certificato non disponibile.");
                        String stato = rs.getString("stato");
                        if ("VALIDATO".equals(stato))
                            throw new IllegalArgumentException("Il documento non ammette piu commenti. Aggiorna la schermata.");
                        if ("RIFIUTATO".equals(stato))
                            throw new IllegalArgumentException("Certificato non disponibile.");
                    }
                }
                // Lettura corrente del legame, indipendente dalle assegnazioni ormai sostituite.
                try (var s = c.prepareStatement("""
                        SELECT certificato_id FROM certificato_servizio
                        WHERE giorno = ? AND servizio = ? AND certificato_id = ? FOR SHARE
                        """)) {
                    servizio(s, accesso);
                    s.setInt(3, certificato);
                    try (var rs = s.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException("Certificato non disponibile per questo servizio.");
                    }
                }
                // Ricalcola l'ora anche dopo l'attesa dei lock: il codice potrebbe essere scaduto.
                autorizza(c, codice, dipendente);
                try (var s = c.prepareStatement("""
                        INSERT INTO commento_certificato
                        (certificato_id, autore_id, giorno, servizio, testo, data_invio)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """)) {
                    s.setInt(1, certificato);
                    s.setInt(2, dipendente);
                    s.setObject(3, accesso.giorno());
                    s.setString(4, accesso.servizio().name());
                    s.setString(5, nota);
                    s.setObject(6, LocalDateTime.now(orologio));
                    if (s.executeUpdate() != 1) throw new SQLException("Commento non salvato.");
                }
                c.commit();
            } catch (SQLException | RuntimeException errore) {
                try { c.rollback(); } catch (SQLException rollback) { errore.addSuppressed(rollback); }
                throw errore;
            }
        }
    }

    private static List<Commento> commenti(Connection c, int certificato) throws SQLException {
        try (var s = c.prepareStatement("""
                SELECT n.autore_id, CONCAT(d.nome, ' ', d.cognome) AS autore,
                       n.giorno, n.servizio, n.data_invio, n.testo
                FROM commento_certificato n JOIN dipendente d ON d.id = n.autore_id
                WHERE n.certificato_id = ? ORDER BY n.data_invio, n.id
                """)) {
            s.setInt(1, certificato);
            var lista = new ArrayList<Commento>();
            try (var rs = s.executeQuery()) {
                while (rs.next()) lista.add(new Commento(rs.getInt("autore_id"), rs.getString("autore"),
                        rs.getObject("giorno", LocalDate.class), Servizio.valueOf(rs.getString("servizio")),
                        rs.getObject("data_invio", LocalDateTime.class), rs.getString("testo")));
            }
            return List.copyOf(lista);
        }
    }
    private static void servizio(PreparedStatement s, AccessoServizioCaposala a) throws SQLException {
        s.setObject(1, a.giorno());
        s.setString(2, a.servizio().name());
    }
    private static Riepilogo riepilogo(ResultSet rs) throws SQLException {
        return new Riepilogo(rs.getInt("id"), rs.getString("dipendente"), rs.getString("titolo"),
                rs.getObject("data_inizio", LocalDate.class), rs.getObject("data_fine", LocalDate.class));
    }
}
