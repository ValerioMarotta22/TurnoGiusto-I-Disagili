package it.disagili.turnogiusto.model;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Rappresenta una richiesta di scambio tra due dipendenti.
 *
 * US14: creazione e accettazione da parte del collega.
 * US12: approvazione o rifiuto del responsabile.
 * US16: consultazione dello storico da parte del titolare.
 */
public record RichiestaScambio(

        // Identificativo della richiesta nel database.
        Integer id,

        // Dipendente che propone lo scambio.
        int richiedenteId,

        // Dipendente che riceve la proposta.
        int destinatarioId,

        // Turno originale del richiedente.
        RiferimentoTurno turnoRichiedente,

        // Turno originale del destinatario.
        RiferimentoTurno turnoDestinatario,

        // Stato attuale della richiesta.
        StatoScambio stato,

        // Momento in cui viene inviata la richiesta.
        LocalDateTime dataRichiesta,

        // Eventuale motivazione del richiedente.
        String motivazione,

        // ID dell'account che approva o rifiuta.
        Integer responsabileId,

        // Momento della decisione finale.
        LocalDateTime dataDecisione,

        // Eventuale motivazione del rifiuto.
        String motivazioneRifiuto

) {

    /**
     * Controlla la validità dei dati fondamentali
     * della richiesta di scambio.
     */
    public RichiestaScambio {

        if (id != null && id <= 0) {
            throw new IllegalArgumentException(
                    "Identificativo della richiesta non valido."
            );
        }

        if (richiedenteId <= 0 || destinatarioId <= 0) {
            throw new IllegalArgumentException(
                    "Gli identificativi dei dipendenti devono essere positivi."
            );
        }

        if (richiedenteId == destinatarioId) {
            throw new IllegalArgumentException(
                    "Un dipendente non può scambiare un turno con sé stesso."
            );
        }

        Objects.requireNonNull(turnoRichiedente,
                "Il turno del richiedente è obbligatorio.");

        Objects.requireNonNull(turnoDestinatario,
                "Il turno del destinatario è obbligatorio.");

        Objects.requireNonNull(stato,
                "Lo stato della richiesta è obbligatorio.");

        Objects.requireNonNull(dataRichiesta,
                "La data della richiesta è obbligatoria.");

        if (turnoRichiedente.equals(turnoDestinatario)) {
            throw new IllegalArgumentException(
                    "Non è possibile scambiare due turni identici."
            );
        }
        // Se presente, l'ID del responsabile deve essere valido.
        if (responsabileId != null && responsabileId <= 0) {
            throw new IllegalArgumentException(
                    "Identificativo del responsabile non valido."
            );
        }

        // Identifica le decisioni definitive del caposala o del titolare.
        boolean decisioneResponsabile =
                stato == StatoScambio.APPROVATO
                        || stato == StatoScambio.RIFIUTATO;

        // Una decisione definitiva deve sempre essere tracciabile.
        // Questi dati saranno utilizzati anche nello storico US16.
        if (decisioneResponsabile) {

            if (responsabileId == null) {
                throw new IllegalArgumentException(
                        "Il responsabile della decisione è obbligatorio."
                );
            }

            if (dataDecisione == null) {
                throw new IllegalArgumentException(
                        "La data della decisione è obbligatoria."
                );
            }

            if (dataDecisione.isBefore(dataRichiesta)) {
                throw new IllegalArgumentException(
                        "La decisione non può precedere la richiesta."
                );
            }
        }
        // Il rifiuto del responsabile deve essere motivato,
        // affinché entrambi i dipendenti conoscano il motivo.
        if (stato == StatoScambio.RIFIUTATO
                && (motivazioneRifiuto == null
                || motivazioneRifiuto.isBlank())) {

            throw new IllegalArgumentException(
                    "La motivazione del rifiuto è obbligatoria."
            );
        }

        // Rimuove eventuali spazi superflui dalle motivazioni.
        if (motivazione != null) {
            motivazione = motivazione.strip();
        }

        if (motivazioneRifiuto != null) {
            motivazioneRifiuto = motivazioneRifiuto.strip();
        }
    }
    /**
     * Una richiesta è attiva finché attende una risposta.
     * Serve a impedire che la stessa assegnazione venga
     * coinvolta contemporaneamente in più scambi.
     */
    public boolean attiva() {

        return stato == StatoScambio.IN_ATTESA_COLLEGA
                || stato == StatoScambio.IN_ATTESA_CAPOSALA
                || stato == StatoScambio.IN_ATTESA_TITOLARE;
    }

    /**
     * Indica se la richiesta deve essere valutata
     * dal caposala competente.
     */
    public boolean daValutareCaposala() {

        return stato == StatoScambio.IN_ATTESA_CAPOSALA;
    }

    /** Il primo turno in ordine cronologico può anche essere quello del collega. */
    public boolean scadutaIl(LocalDateTime ora) {
        return attiva() && (!ora.isBefore(turnoRichiedente.inizio())
                || !ora.isBefore(turnoDestinatario.inizio()));
    }

    /**
     * Indica se la richiesta deve essere valutata
     * direttamente dal titolare.
     */
    public boolean daValutareTitolare() {

        return stato == StatoScambio.IN_ATTESA_TITOLARE;
    }

    /**
     * Indica se lo scambio è stato approvato.
     */
    public boolean approvata() {

        return stato == StatoScambio.APPROVATO;
    }
    /**
     * Verifica se un determinato dipendente ha già
     * impegnato uno specifico turno in questa richiesta.
     *
     * Il controllo considera entrambi i partecipanti
     * e soltanto le richieste ancora attive.
     */
    public boolean coinvolgeAssegnazione(
            int dipendenteId,
            RiferimentoTurno turno
    ) {

        Objects.requireNonNull(turno,
                "Il turno da verificare è obbligatorio.");

        // Le richieste concluse non impediscono
        // la creazione di nuovi scambi.
        if (!attiva()) {
            return false;
        }

        // Controlliamo se il dipendente è il richiedente
        // e ha proposto proprio questo turno.
        boolean coinvolgeRichiedente =
                richiedenteId == dipendenteId
                        && turnoRichiedente.equals(turno);

        // Controlliamo anche il destinatario,
        // perché il suo turno è coinvolto nello scambio.
        boolean coinvolgeDestinatario =
                destinatarioId == dipendenteId
                        && turnoDestinatario.equals(turno);

        return coinvolgeRichiedente
                || coinvolgeDestinatario;
    }

}
