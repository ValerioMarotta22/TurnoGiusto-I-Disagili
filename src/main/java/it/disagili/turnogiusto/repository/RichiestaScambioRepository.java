package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import java.sql.*;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** US12. Il salvataggio tocca solo le due assegnazioni, gli incarichi liberati e la richiesta. */
public class RichiestaScambioRepository {
    private final FornitoreConnessioni connessioni;

    public RichiestaScambioRepository() { this(Database::getConnection); }
    public RichiestaScambioRepository(FornitoreConnessioni connessioni) {
        this.connessioni = Objects.requireNonNull(connessioni);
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

    public List<Voce> inAttesa() throws SQLException {
        var voci = new ArrayList<Voce>();
        try (var c = connessioni.apri(); var s = c.prepareStatement("""
                SELECT r.*, CONCAT(a.nome,' ',a.cognome) AS primo, CONCAT(b.nome,' ',b.cognome) AS secondo
                FROM richiesta_scambio r JOIN dipendente a ON a.id=r.richiedente_id
                JOIN dipendente b ON b.id=r.destinatario_id
                WHERE r.stato='IN_ATTESA_TITOLARE' ORDER BY r.data_richiesta,r.id
                """); var rs = s.executeQuery()) {
            while (rs.next()) voci.add(new Voce(leggi(rs), rs.getString("primo"), rs.getString("secondo")));
        }
        return List.copyOf(voci);
    }

    private static RiferimentoTurno turno(ResultSet rs, String parte) throws SQLException {
        return new RiferimentoTurno(Servizio.valueOf(rs.getString("servizio_" + parte)),
                Ruolo.valueOf(rs.getString("ruolo_" + parte)),
                rs.getObject("inizio_" + parte, LocalDateTime.class),
                rs.getObject("fine_" + parte, LocalDateTime.class));
    }

    private static RichiestaScambio leggi(ResultSet rs) throws SQLException {
        return new RichiestaScambio(rs.getInt("id"), rs.getInt("richiedente_id"), rs.getInt("destinatario_id"),
                turno(rs, "richiedente"), turno(rs, "destinatario"), StatoScambio.valueOf(rs.getString("stato")),
                rs.getObject("data_richiesta", LocalDateTime.class), rs.getString("motivazione"),
                rs.getObject("responsabile_id", Integer.class), rs.getObject("data_decisione", LocalDateTime.class),
                rs.getString("motivazione_rifiuto"));
    }

    public Dati carica(Connection c, int id) throws SQLException {
        RichiestaScambio richiesta;
        try (var s = c.prepareStatement("SELECT * FROM richiesta_scambio WHERE id=? FOR UPDATE")) {
            s.setInt(1, id);
            try (var rs = s.executeQuery()) {
                if (!rs.next()) throw new IllegalStateException("Richiesta non trovata.");
                richiesta = leggi(rs);
            }
        }
        if (!richiesta.daValutareTitolare()) throw new IllegalStateException("Richiesta non più in attesa.");
        var lunedi = richiesta.turnoRichiedente().inizio().toLocalDate()
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        var altro = richiesta.turnoDestinatario().inizio().toLocalDate();
        if (altro.isBefore(lunedi) || !altro.isBefore(lunedi.plusWeeks(1))) {
            throw new IllegalStateException("Sono supportati solo scambi nella stessa settimana.");
        }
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

    public void decidi(Connection c, RichiestaScambio r, List<String> avvisi) throws SQLException {
        aggiornaUnaRiga(c, """
                UPDATE richiesta_scambio SET stato=?, responsabile_id=?, data_decisione=?,
                    motivazione_rifiuto=?, avvisi_confermati=? WHERE id=? AND stato='IN_ATTESA_TITOLARE'
                """, r.stato().name(), r.responsabileId(), r.dataDecisione(), r.motivazioneRifiuto(),
                avvisi.isEmpty() ? null : String.join("\n", avvisi), r.id());
    }
}
