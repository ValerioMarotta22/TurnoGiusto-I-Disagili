package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/** US13A/B. Tutte le operazioni usano la connessione aperta dal service. */
public class SostituzioneRepository {

    /** Serializza le conferme sulla settimana, anche quando riguardano due posti diversi. */
    public void bloccaPiano(Connection c, LocalDate lunedi) throws SQLException {
        try (var s = c.prepareStatement("SELECT id FROM piano WHERE inizio_settimana = ? FOR UPDATE")) {
            s.setObject(1, lunedi);
            try (var r = s.executeQuery()) {
                if (!r.next()) throw new IllegalStateException("Piano non più disponibile. Ricarica la settimana.");
            }
        }
    }

    /** Legge gli orari reali del piano. Le assenze coincidenti non moltiplicano le righe. */
    public List<PostoAssegnato> posti(Connection c, LocalDate dal, LocalDate alEscluso) throws SQLException {
        String sql = """
                SELECT a.id, t.id turno_id, d.id dipendente_id, d.nome, d.cognome,
                       t.ruolo, t.servizio, t.inizio, t.fine, t.posti_richiesti,
                       EXISTS (SELECT 1 FROM assenza x WHERE x.dipendente_id = d.id
                               AND x.inizio < t.fine AND x.fine > t.inizio) assente,
                       EXISTS (SELECT 1 FROM assegnazione_caposala ac WHERE ac.piano_id = t.piano_id
                               AND ac.giorno = DATE(t.inizio) AND ac.servizio = t.servizio
                               AND ac.dipendente_id = d.id) caposala
                FROM turno t JOIN assegnazione_turno a ON a.turno_id = t.id
                JOIN dipendente d ON d.id = a.dipendente_id
                WHERE t.inizio >= ? AND t.inizio < ?
                ORDER BY t.inizio, t.ruolo, d.cognome, d.nome, a.id
                """;
        List<PostoAssegnato> posti = new ArrayList<>();
        try (var s = c.prepareStatement(sql)) {
            s.setObject(1, dal.atStartOfDay());
            s.setObject(2, alEscluso.atStartOfDay());
            try (var r = s.executeQuery()) {
                while (r.next()) {
                    posti.add(new PostoAssegnato(r.getInt("id"), r.getInt("turno_id"), r.getInt("dipendente_id"),
                            r.getString("nome") + " " + r.getString("cognome"), Ruolo.valueOf(r.getString("ruolo")),
                            Servizio.valueOf(r.getString("servizio")), r.getObject("inizio", LocalDateTime.class),
                            r.getObject("fine", LocalDateTime.class), r.getInt("posti_richiesti"),
                            r.getBoolean("assente"), r.getBoolean("caposala")));
                }
            }
        }
        return posti;
    }

    /** Una riga per contratto che interseca la settimana, così US07 può rilevare contratti multipli. */
    public record Persona(Dipendente dipendente, boolean assente) { }

    public List<Persona> personale(Connection c, PostoAssegnato posto) throws SQLException {
        String sql = """
                SELECT d.id, d.nome, d.cognome, d.ruolo, ct.id contratto_id, ct.tipo, ct.ore_settimanali,
                       ct.costo_orario, ct.data_inizio, ct.data_fine,
                       EXISTS (SELECT 1 FROM assenza x WHERE x.dipendente_id = d.id
                               AND x.inizio < ? AND x.fine > ?) assente
                FROM dipendente d JOIN contratto ct ON ct.dipendente_id = d.id
                WHERE ct.data_inizio < ? AND (ct.data_fine IS NULL OR ct.data_fine >= ?)
                """;
        List<Persona> persone = new ArrayList<>();
        try (var s = c.prepareStatement(sql)) {
            s.setObject(1, posto.fine());
            s.setObject(2, posto.inizio());
            s.setObject(3, posto.lunedi().plusWeeks(1));
            s.setObject(4, posto.lunedi());
            try (var r = s.executeQuery()) {
                while (r.next()) {
                    int id = r.getInt("id");
                    Contratto contratto = new Contratto(r.getInt("contratto_id"), id,
                            TipoContratto.valueOf(r.getString("tipo")), r.getInt("ore_settimanali"),
                            r.getBigDecimal("costo_orario"), r.getObject("data_inizio", LocalDate.class),
                            r.getObject("data_fine", LocalDate.class));
                    persone.add(new Persona(new Dipendente(id, r.getString("nome"), r.getString("cognome"),
                            Ruolo.valueOf(r.getString("ruolo")), contratto), r.getBoolean("assente")));
                }
            }
        }
        return persone;
    }

    public List<Disponibilita> fasce(Connection c, Ruolo ruolo) throws SQLException {
        List<Disponibilita> fasce = new ArrayList<>();
        try (var s = c.prepareStatement("""
                SELECT f.dipendente_id, f.giorno_settimana, f.ora_inizio, f.ora_fine
                FROM disponibilita f JOIN dipendente d ON d.id = f.dipendente_id WHERE d.ruolo = ?
                """)) {
            s.setString(1, ruolo.name());
            try (var r = s.executeQuery()) {
                while (r.next()) {
                    fasce.add(new Disponibilita(r.getInt("dipendente_id"), DayOfWeek.of(r.getInt("giorno_settimana")),
                            r.getObject("ora_inizio", LocalTime.class), r.getObject("ora_fine", LocalTime.class)));
                }
            }
        }
        return fasce;
    }

    /** Cambia un solo posto, conservando gli ID, i festivi e gli incarichi di caposala. */
    public void sostituisci(Connection c, PropostaSostituzione proposta) throws SQLException {
        PostoAssegnato posto = proposta.posto();
        // Come in US06B, manteniamo il legame dei certificati con il servizio anche dopo il cambio.
        CollegamentiCertificati.perSettimana(c, posto.lunedi());
        try (var s = c.prepareStatement("""
                UPDATE assegnazione_turno SET dipendente_id = ?
                WHERE id = ? AND turno_id = ? AND dipendente_id = ?
                """)) {
            s.setInt(1, proposta.sostitutoId());
            s.setInt(2, posto.assegnazioneId());
            s.setInt(3, posto.turnoId());
            s.setInt(4, posto.dipendenteId());
            if (s.executeUpdate() != 1) throw new IllegalStateException("Turno cambiato. Ricarica la settimana.");
        }
        CollegamentiCertificati.perSettimana(c, posto.lunedi());
    }

    /** Il registro riguarda decisioni di pianificazione, non consuntivi di presenza. */
    public void registra(Connection c, PropostaSostituzione proposta, int utenteId) throws SQLException {
        PostoAssegnato posto = proposta.posto();
        try (var s = c.prepareStatement("""
                INSERT INTO sostituzione_turno (inizio, fine, servizio, ruolo, sostituito_id,
                                               sostituto_id, minuti_straordinario, autorizzata_da)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, posto.inizio());
            s.setObject(2, posto.fine());
            s.setString(3, posto.servizio().name());
            s.setString(4, posto.ruolo().name());
            s.setInt(5, posto.dipendenteId());
            s.setInt(6, proposta.sostitutoId());
            s.setLong(7, proposta.minutiStraordinario());
            s.setInt(8, utenteId);
            s.executeUpdate();
        }
    }
}
