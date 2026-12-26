package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

/** Controlli sulla connessione della scrittura. Nessun dato sanitario viene restituito al collega. */
final class ConflittiRichieste {
    private ConflittiRichieste() {}

    // La riga esiste anche al primo invio. Tutti i percorsi la bloccano prima
    // delle letture, così due invii simultanei non trovano entrambi il periodo libero.
    static void bloccaDipendente(Connection c, int id) throws SQLException {
        try (var s = c.prepareStatement("SELECT id FROM dipendente WHERE id = ? FOR UPDATE")) {
            s.setInt(1, id);
            try (var r = s.executeQuery()) {
                if (!r.next()) throw new IllegalArgumentException("Dipendente non disponibile.");
            }
        }
    }

    static void certificato(Connection c, int id, CertificatoMalattia documento,
                            LocalDateTime ora, boolean proroga) throws SQLException {
        // La fine del certificato è inclusiva. Ferie, permessi e turni hanno fine esclusiva.
        var inizio = documento.dataInizio().atStartOfDay();
        var fine = documento.dataFine().plusDays(1).atStartOfDay();
        var azione = proroga ? "la proroga" : "il certificato";
        assenze(c, id, inizio, fine, 0, azione);
        scambi(c, id, inizio, fine, ora, azione);
    }

    static void assenza(Connection c, RichiestaAssenza r, LocalDateTime ora) throws SQLException {
        bloccaDipendente(c, r.dipendenteId());
        var azione = r.tipo() == TipoAssenza.FERIE ? "la richiesta di ferie" : "il permesso";
        assenze(c, r.dipendenteId(), r.inizio(), r.fine(), r.id(), azione);
        certificati(c, r.dipendenteId(), r.inizio(), r.fine(), azione);
        scambi(c, r.dipendenteId(), r.inizio(), r.fine(), ora, azione);
    }

    static void bloccaPartecipanti(Connection c, RichiestaScambio r) throws SQLException {
        bloccaDipendente(c, Math.min(r.richiedenteId(), r.destinatarioId()));
        bloccaDipendente(c, Math.max(r.richiedenteId(), r.destinatarioId()));
    }

    static void scambio(Connection c, RichiestaScambio r, LocalDateTime ora) throws SQLException {
        for (int id : List.of(r.richiedenteId(), r.destinatarioId())) {
            // Il collega ha diritto alla riservatezza sul motivo dell'indisponibilità.
            String azione = r.id() != null ? "approvazione" : id == r.richiedenteId() ? "lo scambio" : null;
            for (var turno : List.of(r.turnoRichiedente(), r.turnoDestinatario())) {
                assenze(c, id, turno.inizio(), turno.fine(), 0, azione);
                certificati(c, id, turno.inizio(), turno.fine(), azione);
                if (r.id() == null) scambi(c, id, turno.inizio(), turno.fine(), ora, azione);
            }
        }
    }

    private static void assenze(Connection c, int id, LocalDateTime inizio, LocalDateTime fine,
                                int esclusa, String azione) throws SQLException {
        // In modifica la richiesta non deve entrare in conflitto con se stessa.
        String tipo = cerca(c, """
                SELECT CONCAT(tipo, '_', stato) AS conflitto FROM richiesta_assenza
                WHERE dipendente_id=? AND id<>? AND stato IN ('IN_ATTESA','APPROVATA')
                  AND inizio < ? AND fine > ?
                ORDER BY stato='APPROVATA' DESC, id LIMIT 1 FOR UPDATE
                """, id, esclusa, fine, inizio);
        if (tipo == null) {
            tipo = cerca(c, """
                    SELECT tipo AS conflitto FROM assenza
                    WHERE dipendente_id=? AND inizio < ? AND fine > ? LIMIT 1 FOR UPDATE
                    """, id, fine, inizio);
        }
        if (tipo != null) segnala(azione, switch (tipo) {
            case "FERIE", "FERIE_APPROVATA" -> "Hai già ferie approvate per questo periodo.";
            case "FERIE_IN_ATTESA" -> "Hai già una richiesta di ferie in attesa per questo periodo.";
            case "PERMESSO", "PERMESSO_APPROVATA" -> "Hai già un permesso approvato per questo periodo.";
            case "PERMESSO_IN_ATTESA" -> "Hai già una richiesta di permesso in attesa per questo periodo.";
            default -> "Hai già un certificato medico attivo per questo periodo.";
        });
    }

    private static void certificati(Connection c, int id, LocalDateTime inizio,
                                    LocalDateTime fine, String azione) throws SQLException {
        if (cerca(c, """
                SELECT m.stato AS conflitto FROM richiesta_malattia r
                JOIN certificato_malattia m ON m.richiesta_id=r.id
                WHERE r.dipendente_id=? AND m.stato IN ('INVIATO','VALIDATO')
                  AND m.data_inizio < ? AND m.data_fine >= DATE(?) LIMIT 1 FOR UPDATE
                """, id, fine, inizio) != null)
            segnala(azione, "Hai già un certificato medico per questo periodo.");
    }

    private static void scambi(Connection c, int id, LocalDateTime inizio, LocalDateTime fine,
                               LocalDateTime ora, String azione) throws SQLException {
        // Una proposta scaduta non blocca un nuovo invio anche prima del refresh US12.
        var stato = cerca(c, """
                SELECT stato AS conflitto FROM richiesta_scambio
                WHERE (richiedente_id=? OR destinatario_id=?)
                  AND (stato='APPROVATO' OR (stato IN ('IN_ATTESA_COLLEGA','IN_ATTESA_CAPOSALA','IN_ATTESA_TITOLARE')
                       AND inizio_richiedente > ? AND inizio_destinatario > ?))
                  AND ((inizio_richiedente < ? AND fine_richiedente > ?)
                    OR (inizio_destinatario < ? AND fine_destinatario > ?))
                LIMIT 1 FOR UPDATE
                """, id, id, ora, ora, fine, inizio, fine, inizio);
        if (stato != null) segnala(azione, "Hai già uno scambio "
                + ("APPROVATO".equals(stato) ? "approvato" : "in attesa") + " per questo periodo.");
    }

    private static void segnala(String azione, String motivo) {
        if ("approvazione".equals(azione)) throw new IllegalArgumentException(
                "Impossibile approvare lo scambio. Un partecipante non è disponibile per uno dei turni.");
        if (azione == null) throw new IllegalArgumentException("Impossibile inviare lo scambio. Il collega non è disponibile per uno dei turni.");
        throw new IllegalArgumentException("Impossibile inviare " + azione + ". " + motivo);
    }

    private static String cerca(Connection c, String sql, Object... parametri) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            for (int i = 0; i < parametri.length; i++) s.setObject(i + 1, parametri[i]);
            try (var r = s.executeQuery()) {
                return r.next() ? r.getString("conflitto") : null;
            }
        }
    }
}
