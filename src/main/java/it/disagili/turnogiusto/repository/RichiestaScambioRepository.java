package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import java.sql.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** US12. Il salvataggio tocca solo le due assegnazioni, gli incarichi liberati e la richiesta. */
public class RichiestaScambioRepository {
    private final FornitoreConnessioni connessioni;
    private final Clock orologio;

    public RichiestaScambioRepository() { this(Database::getConnection); }
    public RichiestaScambioRepository(FornitoreConnessioni connessioni) {
        this(connessioni, Clock.system(ZoneId.of("Europe/Rome")));
    }

    RichiestaScambioRepository(FornitoreConnessioni connessioni, Clock orologio) {
        this.connessioni = Objects.requireNonNull(connessioni);
        this.orologio = Objects.requireNonNull(orologio);
    }

    public record Voce(RichiestaScambio richiesta, String richiedente, String destinatario) {}

    public record Dati(RichiestaScambio richiesta, PianoSettimanale piano, List<AssegnazioneTurno> confinanti,
                       List<Dipendente> persone, List<Contratto> contratti, List<Assenza> assenze) {
        // Una stessa persona può avere contratti diversi in periodi diversi.
        public List<Dipendente> dipendentiIl(LocalDate giorno) {
            return persone.stream().map(d -> {
                var validi = contratti.stream().filter(c -> c.getDipendenteId() == d.getId()
                        && c.isValidoIl(giorno)).toList();
                return new Dipendente(d.getId(), d.getNome(), d.getCognome(), d.getRuolo(),
                        validi.size() == 1 ? validi.get(0) : null);
            }).toList();
        }
    }

    @FunctionalInterface
    public interface Operazione<T> { T esegui(Connection c) throws SQLException; }

    // Le connessioni sono dedicate e chiuse al termine. SERIALIZABLE mantiene stabili
    // anche le letture di contratti, assenze e confinanti durante la decisione.
    public <T> T transazione(Operazione<T> operazione) throws SQLException {
        try (var c = connessioni.apri()) {
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                T esito = operazione.esegui(c);
                c.commit();
                return esito;
            } catch (SQLException | RuntimeException errore) {
                try { c.rollback(); } catch (SQLException causa) { errore.addSuppressed(causa); }
                throw errore;
            }
        }
    }

    private static final String VOCI = """
            SELECT r.*, CONCAT(a.nome,' ',a.cognome) AS primo, CONCAT(b.nome,' ',b.cognome) AS secondo
            FROM richiesta_scambio r JOIN dipendente a ON a.id=r.richiedente_id
            JOIN dipendente b ON b.id=r.destinatario_id
            """;

    // Il piano può essere ricreato con ID diversi. Identifichiamo le assegnazioni
    // con settimana, servizio, ruolo, orari e persona, come nel salvataggio.
    // US16 usa gli stessi riferimenti per consultare le richieste, senza bloccarle.
    static final String PIANO_SCAMBI = """
            FROM richiesta_scambio r
            LEFT JOIN piano p ON p.inizio_settimana =
                DATE_SUB(DATE(r.inizio_richiedente), INTERVAL WEEKDAY(r.inizio_richiedente) DAY)
            LEFT JOIN turno t ON t.piano_id=p.id AND t.servizio=r.servizio_richiedente
                AND t.ruolo=r.ruolo_richiedente AND t.inizio=r.inizio_richiedente AND t.fine=r.fine_richiedente
            LEFT JOIN turno u ON u.piano_id=p.id AND u.servizio=r.servizio_destinatario
                AND u.ruolo=r.ruolo_destinatario AND u.inizio=r.inizio_destinatario AND u.fine=r.fine_destinatario
            LEFT JOIN assegnazione_turno x ON x.turno_id=t.id AND x.dipendente_id=r.richiedente_id
            LEFT JOIN assegnazione_turno y ON y.turno_id=u.id AND y.dipendente_id=r.destinatario_id
            LEFT JOIN assegnazione_turno dx ON dx.turno_id=t.id AND dx.dipendente_id=r.destinatario_id
            LEFT JOIN assegnazione_turno dy ON dy.turno_id=u.id AND dy.dipendente_id=r.richiedente_id
            LEFT JOIN assegnazione_caposala ca ON ca.piano_id=p.id AND ca.giorno=DATE(t.inizio)
                AND ca.servizio=t.servizio AND ca.confermato AND ca.dipendente_id=r.richiedente_id
            LEFT JOIN assegnazione_caposala cb ON cb.piano_id=p.id AND cb.giorno=DATE(u.inizio)
                AND cb.servizio=u.servizio AND cb.confermato AND cb.dipendente_id=r.destinatario_id
            """;

    private static final String PENDENTI = """
            SELECT r.*, (x.id IS NULL OR y.id IS NULL) AS posto_perso,
                   (dx.id IS NOT NULL OR dy.id IS NOT NULL) AS doppio_posto,
                   (ca.dipendente_id IS NOT NULL OR cb.dipendente_id IS NOT NULL) AS coinvolge_capo
            """ + PIANO_SCAMBI + """
            WHERE r.stato IN ('IN_ATTESA_COLLEGA','IN_ATTESA_CAPOSALA','IN_ATTESA_TITOLARE')
            """;

    // Solo filtri SQL costanti interni. I valori passano sempre come parametri.
    private record Verifica(List<RichiestaScambio> attive, StatoScambio modifica) {}

    private Verifica allinea(Connection c, LocalDateTime ora, String filtro,
                                            Object... valori) throws SQLException {
        if (c.getAutoCommit()) throw new IllegalStateException("Serve una transazione per verificare gli scambi.");
        StatoScambio modifica = null;
        var valide = new ArrayList<RichiestaScambio>();
        try (var s = c.prepareStatement(PENDENTI + filtro + " ORDER BY r.id FOR UPDATE")) {
            for (int i = 0; i < valori.length; i++) s.setObject(i + 1, valori[i]);
            try (var rs = s.executeQuery()) {
                while (rs.next()) {
                    var r = leggi(rs);
                    var stato = r.stato();
                    String motivo = null;
                    if (r.scadutaIl(ora)) {
                        stato = StatoScambio.SCADUTO;
                        motivo = "Almeno uno dei due turni è iniziato.";
                    } else if (rs.getBoolean("posto_perso") || rs.getBoolean("doppio_posto")) {
                        stato = StatoScambio.ANNULLATO;
                        motivo = rs.getBoolean("posto_perso") ? "Un’assegnazione originale è cambiata."
                                : "Un partecipante è già assegnato al turno di destinazione.";
                    } else {
                        // La proposta occupa ancora i due posti. Il cambio di incarico
                        // non può mai sostituire l'accettazione del collega.
                        valide.add(r);
                        if (stato != StatoScambio.IN_ATTESA_COLLEGA) {
                            stato = rs.getBoolean("coinvolge_capo") ? StatoScambio.IN_ATTESA_TITOLARE
                                    : StatoScambio.IN_ATTESA_CAPOSALA;
                        }
                    }
                    if (stato != r.stato()) {
                        modifica = stato;
                        // Le chiusure automatiche usano il campo motivazione esistente.
                        // Nessun account viene indicato come autore di un rifiuto.
                        aggiornaUnaRiga(c, """
                                UPDATE richiesta_scambio SET stato=?, data_decisione=?, motivazione_rifiuto=?
                                WHERE id=? AND stato=?
                                """, stato.name(), motivo == null ? null : ora, motivo, r.id(), r.stato().name());
                    }
                }
            }
        }
        return new Verifica(valide, modifica);
    }

    /** Controllo puntuale al clic. Un caposala può agire solo nel proprio servizio. */
    public StatoScambio aggiornaStato(Connection c, LocalDateTime ora, int id,
                                      AccessoServizioCaposala accesso) throws SQLException {
        if (accesso == null) {
            return allinea(c, ora, " AND r.id=? AND r.stato='IN_ATTESA_TITOLARE'", id).modifica();
        }
        return allinea(c, ora, """
                 AND r.id=? AND r.stato='IN_ATTESA_CAPOSALA'
                 AND DATE(r.inizio_richiedente)=? AND r.servizio_richiedente=?
                 AND r.richiedente_id<>? AND r.destinatario_id<>?
                """, id, accesso.giorno(), accesso.servizio().name(),
                accesso.dipendenteId(), accesso.dipendenteId()).modifica();
    }

    public List<Voce> inAttesa() throws SQLException {
        return inAttesa(LocalDateTime.now(orologio));
    }

    public List<Voce> inAttesa(LocalDateTime ora) throws SQLException {
        return transazione(c -> {
            allinea(c, ora, "");
            try (var s = c.prepareStatement(VOCI +
                    " WHERE r.stato='IN_ATTESA_TITOLARE' ORDER BY r.data_richiesta,r.id")) {
                return voci(s);
            }
        });
    }

    /**
     * L'accesso proviene da US23 nella stessa transazione. La cena appartiene
     * al giorno di inizio anche se termina dopo mezzanotte.
     * I due join sulle assegnazioni escludono proposte superate da US06B o US13.
     */
    public List<Voce> inAttesaCaposala(Connection c, AccessoServizioCaposala accesso) throws SQLException {
        return inAttesaCaposala(c, accesso, LocalDateTime.now(orologio));
    }

    public List<Voce> inAttesaCaposala(Connection c, AccessoServizioCaposala accesso, LocalDateTime ora) throws SQLException {
        Objects.requireNonNull(accesso);
        allinea(c, ora, " AND DATE(r.inizio_richiedente)=? AND r.servizio_richiedente=?",
                accesso.giorno(), accesso.servizio().name());
        try (var s = c.prepareStatement(VOCI + """
                JOIN turno t ON t.servizio=r.servizio_richiedente AND t.ruolo=r.ruolo_richiedente
                    AND t.inizio=r.inizio_richiedente AND t.fine=r.fine_richiedente
                JOIN assegnazione_turno x ON x.turno_id=t.id AND x.dipendente_id=r.richiedente_id
                JOIN turno u ON u.piano_id=t.piano_id AND u.servizio=r.servizio_destinatario
                    AND u.ruolo=r.ruolo_destinatario AND u.inizio=r.inizio_destinatario AND u.fine=r.fine_destinatario
                JOIN assegnazione_turno y ON y.turno_id=u.id AND y.dipendente_id=r.destinatario_id
                WHERE r.stato='IN_ATTESA_CAPOSALA' AND r.servizio_richiedente=?
                  AND r.inizio_richiedente>=? AND r.inizio_richiedente<?
                  AND r.richiedente_id<>? AND r.destinatario_id<>?
                  AND NOT EXISTS (
                      SELECT 1 FROM assegnazione_caposala ac
                      WHERE ac.piano_id=t.piano_id AND ac.confermato=TRUE AND (
                          (ac.giorno=DATE(t.inizio) AND ac.servizio=t.servizio AND ac.dipendente_id=r.richiedente_id)
                       OR (ac.giorno=DATE(u.inizio) AND ac.servizio=u.servizio AND ac.dipendente_id=r.destinatario_id)))
                ORDER BY r.data_richiesta,r.id
                """)) {
            s.setString(1, accesso.servizio().name());
            s.setObject(2, accesso.giorno().atStartOfDay());
            s.setObject(3, accesso.giorno().plusDays(1).atStartOfDay());
            s.setInt(4, accesso.dipendenteId());
            s.setInt(5, accesso.dipendenteId());
            return voci(s);
        }
    }

    private static List<Voce> voci(PreparedStatement s) throws SQLException {
        var voci = new ArrayList<Voce>();
        try (var rs = s.executeQuery()) {
            while (rs.next()) voci.add(new Voce(leggi(rs), rs.getString("primo"), rs.getString("secondo")));
        }
        return List.copyOf(voci);
    }

    /**
     * Punto di ingresso per US14 dopo la verifica dell'identità del richiedente.
     * Tutti gli invii devono passare da qui. Il chiamante gestisce commit e rollback.
     * Bloccare i posti in ordine di dipendente serializza anche due proposte inverse.
     */
    public int inserisciSeLibera(Connection c, RichiestaScambio r) throws SQLException {
        if (c.getAutoCommit()) throw new IllegalStateException("Serve una transazione per inviare lo scambio.");
        if (r.id() != null || r.stato() != StatoScambio.IN_ATTESA_COLLEGA
                || r.responsabileId() != null || r.dataDecisione() != null || r.motivazioneRifiuto() != null) {
            throw new IllegalArgumentException("È richiesta una nuova proposta in attesa del collega.");
        }
        var primo = r.turnoRichiedente();
        var secondo = r.turnoDestinatario();
        var lunedi = primo.inizio().toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        if (!secondo.inizio().toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).equals(lunedi)) {
            throw new IllegalArgumentException("Lo scambio richiede due turni della stessa settimana.");
        }
        ConflittiRichieste.bloccaPartecipanti(c, r);
        // US16 conserva gli incarichi all'invio. L'ordine dei blocchi resta quello degli ID.
        boolean capoRichiedente, capoDestinatario;
        if (r.richiedenteId() < r.destinatarioId()) {
            capoRichiedente = bloccaPosto(c, r.richiedenteId(), primo);
            capoDestinatario = bloccaPosto(c, r.destinatarioId(), secondo);
        } else {
            capoDestinatario = bloccaPosto(c, r.destinatarioId(), secondo);
            capoRichiedente = bloccaPosto(c, r.richiedenteId(), primo);
        }

        // Una proposta superata non deve trattenere il posto ancora disponibile.
        var ora = LocalDateTime.now(orologio);
        if (r.scadutaIl(ora)) throw new IllegalStateException("Uno dei turni è già iniziato.");
        var verifica = allinea(c, ora, " AND (r.richiedente_id IN (?,?) OR r.destinatario_id IN (?,?))",
                r.richiedenteId(), r.destinatarioId(), r.richiedenteId(), r.destinatarioId());
        for (var altra : verifica.attive()) {
            if (altra.coinvolgeAssegnazione(r.richiedenteId(), primo)
                    || altra.coinvolgeAssegnazione(r.destinatarioId(), secondo)) {
                throw new IllegalStateException("Uno dei turni è già impegnato in uno scambio attivo.");
            }
        }
        ConflittiRichieste.scambio(c, r, ora);
        try (var s = c.prepareStatement("""
                INSERT INTO richiesta_scambio (richiedente_id, destinatario_id,
                    servizio_richiedente, ruolo_richiedente, inizio_richiedente, fine_richiedente,
                    servizio_destinatario, ruolo_destinatario, inizio_destinatario, fine_destinatario,
                    data_richiesta, motivazione, richiedente_caposala, destinatario_caposala)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, Statement.RETURN_GENERATED_KEYS)) {
            s.setInt(1, r.richiedenteId());
            s.setInt(2, r.destinatarioId());
            scriviTurno(s, 3, primo);
            scriviTurno(s, 7, secondo);
            s.setObject(11, r.dataRichiesta());
            s.setString(12, r.motivazione());
            s.setBoolean(13, capoRichiedente);
            s.setBoolean(14, capoDestinatario);
            if (s.executeUpdate() != 1) throw new SQLException("Invio dello scambio non riuscito.");
            try (var chiavi = s.getGeneratedKeys()) {
                if (!chiavi.next()) throw new SQLException("Identificativo dello scambio mancante.");
                return chiavi.getInt(1);
            }
        }
    }

    private static boolean bloccaPosto(Connection c, int dipendente, RiferimentoTurno turno) throws SQLException {
        try (var s = c.prepareStatement("""
                SELECT a.id, ca.dipendente_id IS NOT NULL AS caposala
                FROM assegnazione_turno a JOIN turno t ON t.id=a.turno_id
                LEFT JOIN assegnazione_caposala ca ON ca.piano_id=t.piano_id AND ca.giorno=DATE(t.inizio)
                    AND ca.servizio=t.servizio AND ca.confermato AND ca.dipendente_id=a.dipendente_id
                WHERE a.dipendente_id=? AND t.servizio=? AND t.ruolo=? AND t.inizio=? AND t.fine=? FOR UPDATE
                """)) {
            s.setInt(1, dipendente);
            scriviTurno(s, 2, turno);
            try (var rs = s.executeQuery()) {
                if (!rs.next()) throw new IllegalStateException("Assegnazione assente. Ricarica il piano.");
                boolean caposala = rs.getBoolean("caposala");
                if (rs.next()) throw new IllegalStateException("Assegnazione ambigua. Ricarica il piano.");
                return caposala;
            }
        }
    }

    private static void scriviTurno(PreparedStatement s, int indice, RiferimentoTurno turno) throws SQLException {
        s.setString(indice, turno.servizio().name());
        s.setString(indice + 1, turno.ruolo().name());
        s.setObject(indice + 2, turno.inizio());
        s.setObject(indice + 3, turno.fine());
    }

    private static RiferimentoTurno turno(ResultSet rs, String parte) throws SQLException {
        return new RiferimentoTurno(Servizio.valueOf(rs.getString("servizio_" + parte)),
                Ruolo.valueOf(rs.getString("ruolo_" + parte)),
                rs.getObject("inizio_" + parte, LocalDateTime.class),
                rs.getObject("fine_" + parte, LocalDateTime.class));
    }

    static RichiestaScambio leggi(ResultSet rs) throws SQLException {
        return new RichiestaScambio(rs.getInt("id"), rs.getInt("richiedente_id"), rs.getInt("destinatario_id"),
                turno(rs, "richiedente"), turno(rs, "destinatario"), StatoScambio.valueOf(rs.getString("stato")),
                rs.getObject("data_richiesta", LocalDateTime.class), rs.getString("motivazione"),
                rs.getObject("responsabile_id", Integer.class), rs.getObject("data_decisione", LocalDateTime.class),
                rs.getString("motivazione_rifiuto"));
    }

    /** US14: richieste inviate e ricevute dal dipendente, dopo aver chiuso quelle superate. */
    public List<Voce> delDipendente(Connection c, int dipendenteId, LocalDateTime ora) throws SQLException {
        allinea(c, ora, " AND (r.richiedente_id=? OR r.destinatario_id=?)", dipendenteId, dipendenteId);
        try (var s = c.prepareStatement(VOCI
                + " WHERE r.richiedente_id=? OR r.destinatario_id=? ORDER BY r.data_richiesta DESC, r.id DESC")) {
            s.setInt(1, dipendenteId);
            s.setInt(2, dipendenteId);
            return voci(s);
        }
    }

    /** US14: controllo al clic del collega. Restituisce il nuovo stato se la proposta era superata. */
    public StatoScambio aggiornaStatoCollega(Connection c, LocalDateTime ora, int id) throws SQLException {
        return allinea(c, ora, " AND r.id=? AND r.stato='IN_ATTESA_COLLEGA'", id).modifica();
    }

    public Dati caricaCollega(Connection c, int id) throws SQLException {
        return caricaPerStato(c, id, StatoScambio.IN_ATTESA_COLLEGA);
    }

    /** US14: l'accettazione ricontrolla assenze e certificati nati dopo l'invio. */
    public void verificaIndisponibilita(Connection c, RichiestaScambio r, LocalDateTime ora) throws SQLException {
        try {
            ConflittiRichieste.scambio(c, r, ora);
        } catch (IllegalArgumentException indisponibile) {
            throw new IllegalStateException(
                    "Impossibile accettare lo scambio. Un partecipante non è disponibile per uno dei turni.");
        }
    }

    /** US14: risposta del collega. La data si registra solo quando la richiesta si chiude. */
    public void rispondiCollega(Connection c, int id, StatoScambio nuovo, LocalDateTime ora) throws SQLException {
        if (nuovo != StatoScambio.RIFIUTATO_COLLEGA && nuovo != StatoScambio.IN_ATTESA_CAPOSALA
                && nuovo != StatoScambio.IN_ATTESA_TITOLARE) {
            throw new IllegalArgumentException("Risposta del collega non valida.");
        }
        aggiornaUnaRiga(c, "UPDATE richiesta_scambio SET stato=?, data_decisione=? WHERE id=? AND stato='IN_ATTESA_COLLEGA'",
                nuovo.name(), nuovo == StatoScambio.RIFIUTATO_COLLEGA ? ora : null, id);
    }

    /**
     * Recupera una richiesta riservata al titolare.
     * Mantiene il comportamento già implementato.
     */
    public Dati carica(Connection c, int id)
            throws SQLException {

        return caricaPerStato(
                c,
                id,
                StatoScambio.IN_ATTESA_TITOLARE
        );
    }

    /**
     * Recupera una richiesta destinata al caposala.
     * Il service dovrà verificare anche la competenza
     * sul servizio interessato e il codice US23.
     */
    public Dati caricaCaposala(Connection c, int id)
            throws SQLException {

        return caricaPerStato(
                c,
                id,
                StatoScambio.IN_ATTESA_CAPOSALA
        );
    }

    /**
     * Metodo comune per recuperare richiesta, piano,
     * contratti, assenze e turni confinanti.
     */
    private Dati caricaPerStato(
            Connection c,
            int id,
            StatoScambio statoAtteso
    ) throws SQLException {
        RichiestaScambio richiesta;
        try (var s = c.prepareStatement("SELECT * FROM richiesta_scambio WHERE id=? FOR UPDATE")) {
            s.setInt(1, id);
            try (var rs = s.executeQuery()) {
                if (!rs.next()) throw new IllegalStateException("Richiesta non trovata.");
                richiesta = leggi(rs);
            }
        }
        // La richiesta deve essere ancora in attesa
        // della decisione del responsabile previsto.
        if (richiesta.stato() != statoAtteso) {

            throw new IllegalStateException(
                    "La richiesta non è più in attesa "
                            + "della tua valutazione."
            );
        }
        return dati(c, richiesta);
    }

    /** Piano, persone, contratti e assenze della settimana in cui ricade la richiesta. */
    public Dati dati(Connection c, RichiestaScambio richiesta) throws SQLException {
        var lunedi = richiesta.turnoRichiedente().inizio().toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var altro = richiesta.turnoDestinatario().inizio().toLocalDate();
        if (altro.isBefore(lunedi) || !altro.isBefore(lunedi.plusWeeks(1))) {
            throw new IllegalStateException("Sono supportati solo scambi nella stessa settimana.");
        }
        return datiSettimana(c, lunedi, richiesta);
    }

    /** US14: la settimana da cui il dipendente sceglie i turni. La richiesta può non esistere ancora. */
    public Dati settimana(Connection c, LocalDate lunedi) throws SQLException {
        return datiSettimana(c, lunedi, null);
    }

    private Dati datiSettimana(Connection c, LocalDate lunedi, RichiestaScambio richiesta) throws SQLException {
        var confinanti = new ArrayList<AssegnazioneTurno>();
        var piano = leggiSettimana(c, lunedi, confinanti);
        var persone = new ArrayList<Dipendente>();
        var contratti = new ArrayList<Contratto>();
        try (var s = c.prepareStatement("""
                SELECT d.id,d.nome,d.cognome,d.ruolo,c.id AS contratto,c.tipo,c.ore_settimanali,
                       c.costo_orario,c.data_inizio,c.data_fine
                FROM dipendente d LEFT JOIN contratto c ON c.dipendente_id=d.id
                    AND c.data_inizio < ? AND (c.data_fine IS NULL OR c.data_fine >= ?)
                WHERE d.id IN (SELECT a.dipendente_id FROM assegnazione_turno a
                    JOIN turno t ON t.id=a.turno_id JOIN piano p ON p.id=t.piano_id WHERE p.inizio_settimana=?)
                ORDER BY d.id,c.id
                """)) {
            s.setObject(1, lunedi.plusWeeks(1));
            s.setObject(2, lunedi);
            s.setObject(3, lunedi);
            try (var rs = s.executeQuery()) {
                int precedente = -1;
                while (rs.next()) {
                    int dip = rs.getInt("id");
                    if (precedente != dip) persone.add(new Dipendente(dip, rs.getString("nome"),
                            rs.getString("cognome"), Ruolo.valueOf(rs.getString("ruolo")), null));
                    precedente = dip;
                    int contratto = rs.getInt("contratto");
                    if (!rs.wasNull()) contratti.add(new Contratto(contratto, dip,
                            TipoContratto.valueOf(rs.getString("tipo")), rs.getInt("ore_settimanali"),
                            rs.getBigDecimal("costo_orario"), rs.getObject("data_inizio", LocalDate.class),
                            rs.getObject("data_fine", LocalDate.class)));
                }
            }
        }
        var assenze = new ArrayList<Assenza>();
        try (var s = c.prepareStatement("SELECT * FROM assenza WHERE inizio < ? AND fine > ?")) {
            // Includiamo anche la coda della cena domenicale.
            s.setObject(1, lunedi.plusDays(8).atStartOfDay());
            s.setObject(2, lunedi.atStartOfDay());
            try (var rs = s.executeQuery()) {
                while (rs.next()) assenze.add(new Assenza(rs.getInt("dipendente_id"),
                        rs.getObject("inizio", LocalDateTime.class), rs.getObject("fine", LocalDateTime.class),
                        TipoAssenza.valueOf(rs.getString("tipo")), rs.getInt("riferimento_id")));
            }
        }
        return new Dati(richiesta, piano, confinanti, persone, contratti, assenze);
    }

    // Leggiamo insieme la settimana e le due giornate di confine sulla connessione
    // della decisione. Il salvataggio ordinario del piano usa una transazione propria.
    private PianoSettimanale leggiSettimana(Connection c, LocalDate lunedi,
                                            List<AssegnazioneTurno> confinanti) throws SQLException {
        record Riga(Servizio servizio, Ruolo ruolo, LocalDateTime inizio, LocalDateTime fine, int posti) {}
        var righe = new LinkedHashMap<Riga, List<AssegnazioneTurno>>();
        try (var s = c.prepareStatement("""
                SELECT t.servizio,t.ruolo,t.inizio,t.fine,t.posti_richiesti,a.dipendente_id,p.inizio_settimana
                FROM turno t JOIN piano p ON p.id=t.piano_id
                LEFT JOIN assegnazione_turno a ON a.turno_id=t.id
                WHERE t.inizio >= ? AND t.inizio < ? ORDER BY t.inizio,t.id,a.dipendente_id
                """)) {
            s.setObject(1, lunedi.minusDays(1).atStartOfDay());
            s.setObject(2, lunedi.plusDays(8).atStartOfDay());
            try (var rs = s.executeQuery()) {
                while (rs.next()) {
                    var inizio = rs.getObject("inizio", LocalDateTime.class);
                    var fine = rs.getObject("fine", LocalDateTime.class);
                    List<AssegnazioneTurno> destinazione = confinanti;
                    if (lunedi.equals(rs.getObject("inizio_settimana", LocalDate.class))) {
                        var riga = new Riga(Servizio.valueOf(rs.getString("servizio")),
                                Ruolo.valueOf(rs.getString("ruolo")), inizio, fine, rs.getInt("posti_richiesti"));
                        destinazione = righe.computeIfAbsent(riga, k -> new ArrayList<>());
                    }
                    int id = rs.getInt("dipendente_id");
                    if (!rs.wasNull()) destinazione.add(new AssegnazioneTurno(id, inizio, fine));
                }
            }
        }
        var turni = new ArrayList<Turno>();
        righe.forEach((r, persone) -> turni.add(new Turno(r.servizio(), r.ruolo(), r.inizio(), r.fine(),
                r.posti(), persone)));
        var incarichi = new ArrayList<AssegnazioneCaposala>();
        try (var s = c.prepareStatement("""
                SELECT a.* FROM assegnazione_caposala a JOIN piano p ON p.id=a.piano_id
                WHERE p.inizio_settimana=? ORDER BY a.giorno,a.servizio
                """)) {
            s.setObject(1, lunedi);
            try (var rs = s.executeQuery()) {
                while (rs.next()) incarichi.add(new AssegnazioneCaposala(rs.getObject("giorno", LocalDate.class),
                        Servizio.valueOf(rs.getString("servizio")), rs.getInt("dipendente_id"),
                        rs.getBoolean("confermato")));
            }
        }
        return new PianoSettimanale(lunedi, turni, incarichi);
    }

    private static void aggiornaUnaRiga(Connection c, String sql, Object... valori) throws SQLException {
        if (c.getAutoCommit()) throw new IllegalStateException("Serve una transazione per lo scambio.");
        try (var s = c.prepareStatement(sql)) {
            for (int i = 0; i < valori.length; i++) s.setObject(i + 1, valori[i]);
            if (s.executeUpdate() != 1) throw new IllegalStateException("Dati cambiati. Riapri la richiesta.");
        }
    }

    private void sostituisci(Connection c, LocalDate lunedi, RiferimentoTurno t, int uscente, int entrante)
            throws SQLException {
        aggiornaUnaRiga(c, """
                UPDATE assegnazione_turno a JOIN turno t ON t.id=a.turno_id JOIN piano p ON p.id=t.piano_id
                SET a.dipendente_id=? WHERE p.inizio_settimana=? AND t.servizio=? AND t.ruolo=?
                    AND t.inizio=? AND t.fine=? AND a.dipendente_id=?
                """, entrante, lunedi, t.servizio().name(), t.ruolo().name(), t.inizio(), t.fine(), uscente);
    }

    public void aggiornaPiano(Connection c, PianoSettimanale prima, PianoSettimanale dopo, RichiestaScambio r)
            throws SQLException {
        var lunedi = prima.inizioSettimana();
        // Ricontrollo finale anche per proposte create prima di questo vincolo.
        ConflittiRichieste.scambio(c, r, LocalDateTime.now(orologio));
        CollegamentiCertificati.perSettimana(c, lunedi);
        sostituisci(c, lunedi, r.turnoRichiedente(), r.richiedenteId(), r.destinatarioId());
        sostituisci(c, lunedi, r.turnoDestinatario(), r.destinatarioId(), r.richiedenteId());
        for (var nuovo : dopo.caposala()) {
            if (prima.caposala().contains(nuovo)) continue;
            var primaId = prima.caposala().stream().filter(a -> a.giorno().equals(nuovo.giorno())
                    && a.servizio() == nuovo.servizio()).findFirst().orElseThrow().dipendenteId();
            aggiornaUnaRiga(c, """
                    UPDATE assegnazione_caposala a JOIN piano p ON p.id=a.piano_id
                    SET a.dipendente_id=?, a.confermato=TRUE WHERE p.inizio_settimana=?
                    AND a.giorno=? AND a.servizio=? AND a.dipendente_id=? AND a.confermato=TRUE
                    """, nuovo.dipendenteId(), lunedi, nuovo.giorno(), nuovo.servizio().name(), primaId);
        }
        CollegamentiCertificati.perSettimana(c, lunedi);
    }
    /**
     * Salva la decisione del titolare sugli scambi
     * che coinvolgono almeno un caposala.
     */
    public void decidi(
            Connection c,
            RichiestaScambio r,
            List<String> avvisi
    ) throws SQLException {

        decidiPerStato(
                c,
                r,
                avvisi,
                StatoScambio.IN_ATTESA_TITOLARE
        );
    }

    /**
     * Salva la decisione del caposala sugli scambi
     * ordinari tra dipendenti.
     */
    public void decidiCaposala(
            Connection c,
            RichiestaScambio r,
            List<String> avvisi
    ) throws SQLException {

        decidiPerStato(
                c,
                r,
                avvisi,
                StatoScambio.IN_ATTESA_CAPOSALA
        );
    }

    /**
     * Salva una decisione definitiva sulla richiesta.
     *
     * Controlla che la richiesta sia ancora nello
     * stato previsto, evitando doppie decisioni.
     */
    private void decidiPerStato(
            Connection c,
            RichiestaScambio r,
            List<String> avvisi,
            StatoScambio statoAtteso
    ) throws SQLException {

        // Sono ammesse soltanto decisioni definitive.
        if (r.stato() != StatoScambio.APPROVATO
                && r.stato() != StatoScambio.RIFIUTATO) {

            throw new IllegalArgumentException(
                    "La decisione deve essere approvata o rifiutata."
            );
        }

        // Aggiorniamo la richiesta soltanto se si trova
        // ancora nello stato atteso dal responsabile.
        aggiornaUnaRiga(c, """
            UPDATE richiesta_scambio
            SET stato = ?,
                responsabile_id = ?,
                data_decisione = ?,
                motivazione_rifiuto = ?,
                avvisi_confermati = ?
            WHERE id = ?
              AND stato = ?
            """,
                r.stato().name(),
                r.responsabileId(),
                r.dataDecisione(),
                r.motivazioneRifiuto(),
                avvisi.isEmpty()
                        ? null
                        : String.join("\n", avvisi),
                r.id(),
                statoAtteso.name()
        );
    }


}
