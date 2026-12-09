package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.AccessoServizioCaposala;
import it.disagili.turnogiusto.model.Servizio;

import java.sql.Connection;
import java.sql.SQLException;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Clock;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Letture US23. Riutilizza il fornitore di connessioni degli altri repository.
 *
 * Richiede la tabella codice_servizio_caposala definita nella migrazione 11.
 * Preparare lo script non equivale ad applicarlo al database.
 * Usato dalle schermate e dalla consultazione dei certificati US23.
 *
 * Il codice si riferisce al servizio logico, non all'ID del piano: PianoRepository
 * sostituisce infatti il piano a ogni salvataggio, cambiandone gli ID tecnici.
 */
public class GestioneCaposalaRepository {
    /** Solo dati di servizio: nessun contratto, contatto personale o documento medico. */
    public record CollegaServizio(int dipendenteId, String nome,
            it.disagili.turnogiusto.model.Ruolo ruolo, LocalDateTime inizio, LocalDateTime fine) { }

    /**
     * Legge chi e assegnato al medesimo servizio del codice, escluso il caposala stesso.
     * Data e servizio provengono dall'accesso verificato, mai da una scelta libera della UI.
     * Gli orari e il ruolo sono quelli della riga del piano, anche oltre mezzanotte.
     */
    public java.util.List<CollegaServizio> colleghi(String codice, int dipendenteId) throws SQLException {
        verificaParametri(codice, dipendenteId);
        try (var connessione = connessioni.apri()) {
            var accesso = trovaAccesso(connessione, codice, dipendenteId).orElseThrow(() ->
                    new IllegalArgumentException("Codice scaduto oppure incarico non disponibile."));
            try (var s = connessione.prepareStatement("""
                    SELECT DISTINCT d.id, CONCAT(d.nome, ' ', d.cognome) AS nome,
                           t.ruolo, t.inizio, t.fine
                    FROM turno t
                    JOIN assegnazione_turno a ON a.turno_id = t.id
                    JOIN dipendente d ON d.id = a.dipendente_id
                    WHERE DATE(t.inizio) = ? AND t.servizio = ? AND d.id <> ?
                    ORDER BY t.ruolo, nome, d.id, t.inizio, t.fine
                    """)) {
                s.setObject(1, accesso.giorno());
                s.setString(2, accesso.servizio().name());
                s.setInt(3, accesso.dipendenteId());
                var colleghi = new java.util.ArrayList<CollegaServizio>();
                try (var rs = s.executeQuery()) {
                    while (rs.next()) colleghi.add(new CollegaServizio(rs.getInt("id"), rs.getString("nome"),
                            it.disagili.turnogiusto.model.Ruolo.valueOf(rs.getString("ruolo")),
                            rs.getObject("inizio", LocalDateTime.class), rs.getObject("fine", LocalDateTime.class)));
                }
                return java.util.List.copyOf(colleghi);
            }
        }
    }
    private final FornitoreConnessioni connessioni;
    private final Supplier<String> generatoreCodici;
    private final Clock orologio;
    private static final SecureRandom CASUALE = new SecureRandom();

    /** Costruire il repository non apre ancora connessioni al database. */
    public GestioneCaposalaRepository() {
        this(Database::getConnection);
    }

    /** Consente prove con JDBC simulato, senza usare il database locale. */
    public GestioneCaposalaRepository(FornitoreConnessioni connessioni) {
        this(connessioni, GestioneCaposalaRepository::nuovoCodice);
    }

    /** Generatore sostituibile solo nei test del package, per simulare collisioni. */
    GestioneCaposalaRepository(FornitoreConnessioni connessioni, Supplier<String> generatoreCodici) {
        this(connessioni, generatoreCodici, Clock.system(ZoneId.of("Europe/Rome")));
    }

    GestioneCaposalaRepository(FornitoreConnessioni connessioni, Supplier<String> generatoreCodici, Clock orologio) {
        this.connessioni = Objects.requireNonNull(connessioni);
        this.generatoreCodici = Objects.requireNonNull(generatoreCodici);
        this.orologio = Objects.requireNonNull(orologio).withZone(ZoneId.of("Europe/Rome"));
    }

    /** 128 bit casuali, rappresentati con 32 caratteri esadecimali copiabili. */
    private static String nuovoCodice() {
        byte[] bytes = new byte[16];
        CASUALE.nextBytes(bytes);
        return HexFormat.of().withUpperCase().formatHex(bytes);
    }

    /**
     * Restituisce il codice gia salvato oppure ne crea uno nella stessa transazione.
     * Prima blocca e verifica l'incarico attuale: due richieste contemporanee per
     * lo stesso incarico vengono serializzate. Non crea codici per bozze non salvate.
     */
    public AccessoServizioCaposala ottieniOCreaAccesso(
            int dipendenteId, LocalDate giorno, Servizio servizio) throws SQLException {
        if (dipendenteId <= 0) throw new IllegalArgumentException("Identificativo dipendente non valido.");
        Objects.requireNonNull(giorno, "Il giorno è obbligatorio.");
        Objects.requireNonNull(servizio, "Il servizio è obbligatorio.");
        try (Connection connessione = connessioni.apri()) {
            connessione.setAutoCommit(false);
            try {
                bloccaIncarico(connessione, dipendenteId, giorno, servizio);
                String codice = leggiCodiceSalvato(connessione, dipendenteId, giorno, servizio);
                if (codice == null) {
                    codice = inserisciCodice(connessione, dipendenteId, giorno, servizio);
                }
                var accesso = new AccessoServizioCaposala(codice, dipendenteId, giorno, servizio);
                connessione.commit();
                return accesso;
            } catch (SQLException | RuntimeException errore) {
                try { connessione.rollback(); }
                catch (SQLException rollback) { errore.addSuppressed(rollback); }
                throw errore;
            }
            // Connessione propria, chiusa dal try-with-resources; nessuna connessione
            // esterna viene usata o modificata da questo metodo.
        }
    }

    void bloccaIncarico(Connection connessione, int id, LocalDate giorno, Servizio servizio)
            throws SQLException {
        try (var statement = connessione.prepareStatement("""
                SELECT ac.piano_id FROM assegnazione_caposala ac
                WHERE ac.dipendente_id = ? AND ac.giorno = ? AND ac.servizio = ?
                  AND ac.confermato = TRUE
                  AND (SELECT MAX(f.fine) FROM turno f WHERE f.piano_id = ac.piano_id
                       AND DATE(f.inizio) = ac.giorno AND f.servizio = ac.servizio) > ?
                  AND EXISTS (
                    SELECT 1 FROM turno t JOIN assegnazione_turno a ON a.turno_id = t.id
                    WHERE t.piano_id = ac.piano_id AND DATE(t.inizio) = ac.giorno
                      AND t.servizio = ac.servizio AND a.dipendente_id = ac.dipendente_id
                  )
                FOR UPDATE
                """)) {
            impostaServizio(statement, id, giorno, servizio);
            statement.setObject(4, LocalDateTime.now(orologio));
            try (var righe = statement.executeQuery()) {
                if (!righe.next()) throw new IllegalArgumentException(
                        "Non risulti caposala confermato e assegnato a questo servizio.");
                if (righe.next()) throw new SQLException("Incarico caposala presente in più piani.");
            }
        }
    }

    private String leggiCodiceSalvato(Connection connessione, int id, LocalDate giorno, Servizio servizio)
            throws SQLException {
        // Lettura corrente con lock, anche dopo aver atteso la transazione di un altro accesso.
        try (var statement = connessione.prepareStatement("""
                SELECT codice FROM codice_servizio_caposala
                WHERE dipendente_id = ? AND giorno = ? AND servizio = ? FOR UPDATE
                """)) {
            impostaServizio(statement, id, giorno, servizio);
            try (var righe = statement.executeQuery()) {
                if (!righe.next()) return null;
                String codice = righe.getString("codice");
                if (codice == null || !codice.matches("[0-9A-F]{32}")) {
                    throw new SQLException("Codice caposala salvato non valido.");
                }
                if (righe.next()) throw new SQLException("Più codici per lo stesso incarico.");
                return codice;
            }
        }
    }

    private String inserisciCodice(Connection connessione, int id, LocalDate giorno, Servizio servizio)
            throws SQLException {
        // Collisione casuale estremamente improbabile: il vincolo UNIQUE la impedisce.
        // Non usiamo un upsert che potrebbe trasferire il codice di un altro servizio.
        for (int tentativo = 0; tentativo < 3; tentativo++) {
            String codice = generatoreCodici.get();
            if (codice == null || !codice.matches("[0-9A-F]{32}")) {
                throw new IllegalStateException("Il generatore ha prodotto un codice non valido.");
            }
            try (var statement = connessione.prepareStatement("""
                    INSERT INTO codice_servizio_caposala (dipendente_id, giorno, servizio, codice)
                    VALUES (?, ?, ?, ?)
                    """)) {
                impostaServizio(statement, id, giorno, servizio);
                statement.setString(4, codice);
                if (statement.executeUpdate() != 1) throw new SQLException("Codice caposala non salvato.");
                return codice;
            } catch (SQLException errore) {
                // 1062 e il codice MySQL per una chiave duplicata; altri errori non si ignorano.
                if (errore.getErrorCode() != 1062 || tentativo == 2) throw errore;
                String esistente = leggiCodiceSalvato(connessione, id, giorno, servizio);
                if (esistente != null) return esistente;
            }
        }
        throw new SQLException("Impossibile generare un codice univoco.");
    }

    private static void impostaServizio(java.sql.PreparedStatement statement,
                                       int id, LocalDate giorno, Servizio servizio) throws SQLException {
        statement.setInt(1, id);
        statement.setObject(2, giorno);
        statement.setString(3, servizio.name());
    }

    /**
     * Cerca il codice per il dipendente della sessione e chiude la connessione
     * aperta qui. Il service deve ricavare l'ID dall'utente autenticato.
     * Un codice inesistente, di un collega o non piu autorizzato produce empty.
     */
    public Optional<AccessoServizioCaposala> trovaAccesso(String codice, int dipendenteId)
            throws SQLException {
        verificaParametri(codice, dipendenteId);
        try (Connection connessione = connessioni.apri()) {
            return trovaAccesso(connessione, codice, dipendenteId);
        }
    }

    /**
     * Versione per una connessione gia aperta dal chiamante.
     * Chiude solo statement e risultato: NON chiude la connessione, non cambia
     * autoCommit e non esegue commit o rollback.
     * Questa lettura non blocca il piano: il salvataggio di un commento
     * verifica nuovamente autorizzazione e stato nella propria transazione.
     */
    public Optional<AccessoServizioCaposala> trovaAccesso(
            Connection connessione, String codice, int dipendenteId) throws SQLException {
        Objects.requireNonNull(connessione);
        verificaParametri(codice, dipendenteId);

        // EXISTS evita duplicati se il dipendente compare in piu righe del servizio.
        // Si confronta DATE(inizio): la cena oltre mezzanotte resta del giorno iniziale.
        // BINARY mantiene il confronto del codice sensibile a maiuscole/minuscole,
        // come il confronto Java, anche con una collation MySQL non sensibile al caso.
        String sql = """
                SELECT c.codice, c.dipendente_id, c.giorno, c.servizio
                FROM codice_servizio_caposala c
                WHERE BINARY c.codice = BINARY ? AND c.dipendente_id = ?
                  AND EXISTS (
                    SELECT 1
                    FROM assegnazione_caposala ac
                    JOIN turno t ON t.piano_id = ac.piano_id
                                AND t.servizio = ac.servizio
                                AND DATE(t.inizio) = ac.giorno
                    JOIN assegnazione_turno a ON a.turno_id = t.id
                                            AND a.dipendente_id = ac.dipendente_id
                    WHERE ac.giorno = c.giorno AND ac.servizio = c.servizio
                      AND ac.dipendente_id = c.dipendente_id AND ac.confermato = TRUE
                      AND (SELECT MAX(f.fine) FROM turno f WHERE f.piano_id = ac.piano_id
                           AND DATE(f.inizio) = ac.giorno AND f.servizio = ac.servizio) > ?
                  )
                """;
        try (var statement = connessione.prepareStatement(sql)) {
            statement.setString(1, codice.strip());
            statement.setInt(2, dipendenteId);
            // Stesso limite del service: dalla fine compresa il codice non autorizza piu.
            // MAX considera tutti i ruoli, non soltanto la riga del caposala.
            statement.setObject(3, LocalDateTime.now(orologio));
            try (var righe = statement.executeQuery()) {
                if (!righe.next()) return Optional.empty();
                AccessoServizioCaposala accesso;
                try {
                    accesso = new AccessoServizioCaposala(
                            righe.getString("codice"), righe.getInt("dipendente_id"),
                            righe.getObject("giorno", LocalDate.class),
                            Servizio.valueOf(righe.getString("servizio")));
                } catch (IllegalArgumentException | NullPointerException errore) {
                    throw new SQLException("Dati dell'accesso caposala non validi nel database.", errore);
                }
                // Non scegliamo arbitrariamente il primo risultato in caso di dati incoerenti.
                if (righe.next()) {
                    throw new SQLException("Il codice caposala identifica più accessi.");
                }
                return Optional.of(accesso);
            }
        }
    }
    /**
     * Verifica se il dipendente ha almeno un servizio ancora accessibile.
     *
     * Non serve che abbia già generato un codice: il menu deve comparire
     * anche prima del primo accesso alla gestione caposala.
     */
    public boolean haServiziComeCaposala(int dipendenteId)
            throws SQLException {

        if (dipendenteId <= 0) {
            throw new IllegalArgumentException(
                    "L'identificativo del dipendente deve essere positivo."
            );
        }

        String sql = """
                SELECT 1
                FROM assegnazione_caposala ac
                WHERE ac.dipendente_id = ?
                  AND ac.confermato = TRUE
                  AND EXISTS (
                      SELECT 1
                      FROM turno t
                      JOIN assegnazione_turno a ON a.turno_id = t.id
                      WHERE t.piano_id = ac.piano_id
                        AND DATE(t.inizio) = ac.giorno
                        AND t.servizio = ac.servizio
                        AND a.dipendente_id = ac.dipendente_id
                  )
                  AND (
                      SELECT MAX(f.fine)
                      FROM turno f
                      WHERE f.piano_id = ac.piano_id
                        AND DATE(f.inizio) = ac.giorno
                        AND f.servizio = ac.servizio
                  ) > ?
                LIMIT 1
                """;

        try (Connection connessione = connessioni.apri();
             var statement = connessione.prepareStatement(sql)) {

            statement.setInt(1, dipendenteId);
            statement.setObject(2, LocalDateTime.now(orologio));

            try (var risultato = statement.executeQuery()) {
                return risultato.next();
            }
        }
    }

    private static void verificaParametri(String codice, int dipendenteId) {
        if (codice == null || codice.isBlank()) {
            throw new IllegalArgumentException("Inserisci il codice del servizio.");
        }
        if (dipendenteId <= 0) {
            throw new IllegalArgumentException("L'identificativo del dipendente deve essere positivo.");
        }
    }
}
