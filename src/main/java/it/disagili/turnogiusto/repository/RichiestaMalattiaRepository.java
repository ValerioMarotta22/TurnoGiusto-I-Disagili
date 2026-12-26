package it.disagili.turnogiusto.repository;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import it.disagili.turnogiusto.model.RichiestaMalattia;
import java.sql.Statement;
import java.time.LocalDateTime;
import it.disagili.turnogiusto.model.CertificatoMalattia;

/**
 * Gestisce il salvataggio e la lettura delle richieste di malattia.
 *
 * Le regole di invio e le autorizzazioni restano nel service.
 * Ogni operazione aprirà e chiuderà la propria connessione.
 */
public class RichiestaMalattiaRepository {

    /** Lettura filtrata per proprietario: un ID altrui non restituisce documenti. */
    public RichiestaMalattia trovaPersonale(int id, int dipendenteId) throws SQLException {
        try (var connessione = connessioni.apri()) {
            return leggiPersonale(connessione, id, dipendenteId, false);
        }
    }

    private RichiestaMalattia leggiPersonale(Connection connessione, int id, int dipendenteId,
                                            boolean blocca) throws SQLException {
        if (id <= 0 || dipendenteId <= 0) throw new IllegalArgumentException("Richiesta non valida.");
        String titolo;
        String sql = "SELECT titolo FROM richiesta_malattia WHERE id = ? AND dipendente_id = ?"
                + (blocca ? " FOR UPDATE" : "");
        try (var statement = connessione.prepareStatement(sql)) {
            statement.setInt(1, id);
            statement.setInt(2, dipendenteId);
            try (var righe = statement.executeQuery()) {
                if (!righe.next()) throw new IllegalArgumentException("Richiesta non disponibile per questo dipendente.");
                titolo = righe.getString("titolo");
            }
        }
        var certificati = new java.util.ArrayList<CertificatoMalattia>();
        try (var statement = connessione.prepareStatement("""
                SELECT data_inizio, data_fine, nome_file, contenuto_pdf, stato, nota_caposala, motivo_rifiuto
                FROM certificato_malattia WHERE richiesta_id = ? ORDER BY data_invio, id
                """)) {
            statement.setInt(1, id);
            try (var righe = statement.executeQuery()) {
                while (righe.next()) certificati.add(new CertificatoMalattia(
                        righe.getObject("data_inizio", java.time.LocalDate.class),
                        righe.getObject("data_fine", java.time.LocalDate.class),
                        righe.getString("nome_file"), righe.getBytes("contenuto_pdf"),
                        it.disagili.turnogiusto.model.StatoCertificato.valueOf(righe.getString("stato")),
                        righe.getString("nota_caposala"), righe.getString("motivo_rifiuto")));
            }
        }
        if (certificati.isEmpty()) throw new SQLException("Richiesta senza certificati.");
        return new RichiestaMalattia(dipendenteId, titolo, certificati);
    }

    private void verificaPeriodo(Connection c, int dipendente, CertificatoMalattia nuovo,
                                 LocalDateTime invio, Integer richiestaProrogata) throws SQLException {
        var oggi = invio.toLocalDate();
        ConflittiRichieste.certificato(c, dipendente, nuovo, invio, richiestaProrogata != null);
        // Basta un giorno comune. Leggiamo solo le date, compresi i certificati
        // futuri che potrebbero sovrapporsi a una proroga.
        try (var s = c.prepareStatement("""
                SELECT m.richiesta_id, m.data_inizio, m.data_fine
                FROM richiesta_malattia r JOIN certificato_malattia m ON m.richiesta_id = r.id
                WHERE r.dipendente_id = ? AND m.stato IN ('INVIATO', 'VALIDATO')
                  AND m.data_fine >= ? AND m.data_inizio <= ?
                FOR UPDATE
                """)) {
            s.setInt(1, dipendente);
            s.setObject(2, oggi);
            s.setObject(3, nuovo.dataFine());
            try (var righe = s.executeQuery()) {
                while (righe.next()) {
                    var inizio = righe.getObject("data_inizio", java.time.LocalDate.class);
                    var fine = righe.getObject("data_fine", java.time.LocalDate.class);
                    if (!inizio.isAfter(oggi) && !Objects.equals(richiestaProrogata, righe.getInt("richiesta_id"))) {
                        throw new IllegalArgumentException("Hai già un certificato attivo. Per estenderlo apri la richiesta e scegli Prolunga.");
                    }
                    if (!fine.isBefore(nuovo.dataInizio())) {
                        throw new IllegalArgumentException("Il periodo si sovrappone a un certificato già inviato.");
                    }
                }
            }
        }
    }

    /** Blocca la richiesta: due proroghe concorrenti devono rileggere lo storico in sequenza. */
    public void aggiungiProroga(int id, int dipendenteId, CertificatoMalattia proroga,
                               LocalDateTime dataInvio, java.util.function.Consumer<RichiestaMalattia> verifica)
            throws SQLException {
        Objects.requireNonNull(proroga);
        Objects.requireNonNull(dataInvio);
        Objects.requireNonNull(verifica);
        try (var connessione = connessioni.apri()) {
            connessione.setAutoCommit(false);
            try {
                ConflittiRichieste.bloccaDipendente(connessione, dipendenteId);
                var corrente = leggiPersonale(connessione, id, dipendenteId, true);
                verifica.accept(corrente);
                verificaPeriodo(connessione, dipendenteId, proroga, dataInvio, id);
                inserisciCertificato(connessione, id, proroga, dataInvio);
                connessione.commit();
            } catch (SQLException | RuntimeException errore) {
                try { connessione.rollback(); }
                catch (SQLException rollback) { errore.addSuppressed(rollback); }
                throw errore;
            }
        }
    }

    /** Dati leggeri per lo storico: i PDF vengono esclusi dalla lettura dell'elenco. */
    public record Riepilogo(int id, String titolo, LocalDateTime dataInvio,
                            it.disagili.turnogiusto.model.StatoCertificato stato) {
        public Riepilogo(int id, String titolo, LocalDateTime dataInvio) {
            this(id, titolo, dataInvio, null);
        }
    }

    /** Una riga per richiesta, dalla piu recente; filtro sul proprietario nel database. */
    public java.util.List<Riepilogo> trovaPerDipendente(int dipendenteId) throws SQLException {
        if (dipendenteId <= 0) throw new IllegalArgumentException("Dipendente non valido.");
        String sql = """
                SELECT id, titolo, data_invio,
                       (SELECT c.stato FROM certificato_malattia c WHERE c.richiesta_id = richiesta_malattia.id
                        ORDER BY c.data_invio DESC, c.id DESC LIMIT 1) AS stato
                FROM richiesta_malattia
                WHERE dipendente_id = ?
                ORDER BY data_invio DESC, id DESC
                """;
        var elenco = new java.util.ArrayList<Riepilogo>();
        try (Connection connessione = connessioni.apri();
             var statement = connessione.prepareStatement(sql)) {
            statement.setInt(1, dipendenteId);
            try (var risultati = statement.executeQuery()) {
                while (risultati.next()) {
                    elenco.add(new Riepilogo(risultati.getInt("id"), risultati.getString("titolo"),
                            risultati.getObject("data_invio", LocalDateTime.class),
                            it.disagili.turnogiusto.model.StatoCertificato.valueOf(risultati.getString("stato"))));
                }
            }
        }
        return java.util.List.copyOf(elenco);
    }

    /**
     * Permette di ottenere una connessione.
     * Nei test potremo fornire una connessione controllata
     * senza cambiare la configurazione del database del progetto.
     */
    @FunctionalInterface
    public interface Connessioni {
        Connection apri() throws SQLException;
    }

    private final Connessioni connessioni;

    /**
     * Nell'applicazione riutilizziamo la connessione già prevista
     * dal progetto, senza duplicare credenziali o configurazioni.
     */
    public RichiestaMalattiaRepository() {
        this(Database::getConnection);
    }

    public RichiestaMalattiaRepository(Connessioni connessioni) {
        this.connessioni = Objects.requireNonNull(
                connessioni,
                "Il fornitore delle connessioni è obbligatorio."
        );
    }

    /**
     * Salva una nuova richiesta e il suo primo certificato
     * nella stessa transazione.
     *
     * Restituisce l'ID della richiesta dopo il commit.
     * Se un inserimento fallisce, tenta il rollback di entrambe
     * le operazioni e propaga l'errore al chiamante.
     *
     * La richiesta deve essere già stata validata dal service.
     */
    public int salvaNuova(
            RichiestaMalattia richiesta,
            LocalDateTime dataInvio
    ) throws SQLException {
        Objects.requireNonNull(richiesta, "La richiesta è obbligatoria.");
        Objects.requireNonNull(dataInvio, "La data di invio è obbligatoria.");

        // Questo metodo gestisce soltanto l'invio iniziale.
        // Le proroghe saranno aggiunte a una richiesta già esistente.
        if (richiesta.certificati().size() != 1) {
            throw new IllegalArgumentException(
                    "Una nuova richiesta deve contenere un solo certificato."
            );
        }

        // Apriamo una connessione dedicata, chiusa automaticamente
        // all'uscita dal metodo, anche in caso di errore.
        try (Connection connessione = connessioni.apri()) {
            connessione.setAutoCommit(false);

            try {
                ConflittiRichieste.bloccaDipendente(connessione, richiesta.dipendenteId());
                verificaPeriodo(connessione, richiesta.dipendenteId(), richiesta.certificati().getFirst(), dataInvio, null);
                int richiestaId = inserisciRichiesta(
                        connessione,
                        richiesta,
                        dataInvio
                );

                inserisciCertificato(
                        connessione,
                        richiestaId,
                        richiesta.certificati().getFirst(),
                        dataInvio
                );

                // Confermiamo solo dopo il completamento di entrambe le scritture.
                connessione.commit();
                return richiestaId;

            } catch (SQLException | RuntimeException errore) {
                try {
                    connessione.rollback();
                } catch (SQLException erroreRollback) {
                    // Conserviamo anche questo problema senza perdere
                    // l'errore che aveva causato il fallimento iniziale.
                    errore.addSuppressed(erroreRollback);
                }

                throw errore;
            }
        }
    }

    /**
     * Inserisce i dati generali della richiesta e restituisce il suo ID.
     *
     * Usa la connessione ricevuta senza chiuderla e senza fare commit:
     * la stessa transazione dovrà inserire anche il primo certificato.
     */
    private int inserisciRichiesta(
            Connection connessione,
            RichiestaMalattia richiesta,
            LocalDateTime dataInvio
    ) throws SQLException {
        String sql = """
            INSERT INTO richiesta_malattia
                (dipendente_id, titolo, data_invio)
            VALUES (?, ?, ?)
            """;

        // Chiediamo al database di restituire l'ID AUTO_INCREMENT.
        try (var statement = connessione.prepareStatement(
                sql,
                Statement.RETURN_GENERATED_KEYS
        )) {
            statement.setInt(1, richiesta.dipendenteId());
            statement.setString(2, richiesta.titolo());
            statement.setObject(3, dataInvio);

            if (statement.executeUpdate() != 1) {
                throw new SQLException(
                        "Inserimento della richiesta non riuscito."
                );
            }

            // L'ID servirà per collegare il PDF alla richiesta appena inserita.
            try (var risultati = statement.getGeneratedKeys()) {
                if (!risultati.next()) {
                    throw new SQLException(
                            "Il database non ha restituito l'ID della richiesta."
                    );
                }

                int richiestaId = risultati.getInt(1);

                if (richiestaId <= 0) {
                    throw new SQLException(
                            "Il database ha restituito un ID richiesta non valido."
                    );
                }

                return richiestaId;
            }
        }
    }
    /**
     * Inserisce un certificato collegandolo alla richiesta indicata.
     *
     * Non sostituisce i documenti precedenti: ogni chiamata aggiunge
     * una nuova riga, utilizzabile anche per una futura proroga.
     *
     * La connessione appartiene all'operazione chiamante:
     * questo metodo non la chiude e non esegue commit o rollback.
     */
    private void inserisciCertificato(
            Connection connessione,
            int richiestaId,
            CertificatoMalattia certificato,
            LocalDateTime dataInvio
    ) throws SQLException {
        String sql = """
            INSERT INTO certificato_malattia
                (richiesta_id, data_inizio, data_fine,
                 nome_file, contenuto_pdf, data_invio, stato, nota_caposala)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

        try (var statement = connessione.prepareStatement(sql)) {
            // Collega il documento alla richiesta, non direttamente all'account.
            statement.setInt(1, richiestaId);

            statement.setObject(2, certificato.dataInizio());
            statement.setObject(3, certificato.dataFine());
            statement.setString(4, certificato.nomeFile());

            // Salviamo il contenuto del documento, non il percorso sul PC.
            statement.setBytes(5, certificato.contenutoPdf());

            statement.setObject(6, dataInvio);
            statement.setString(7, certificato.stato().name());
            statement.setString(8, certificato.notaCaposala());

            if (statement.executeUpdate() != 1) {
                throw new SQLException(
                        "Inserimento del certificato non riuscito."
                );
            }
        }
        // US23: primo invio e proroghe conservano i servizi coinvolti nello stesso commit.
        CollegamentiCertificati.perRichiesta(connessione, richiestaId);
    }
}
