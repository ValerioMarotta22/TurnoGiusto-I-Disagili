package it.disagili.turnogiusto.model;

/**
 * Rappresenta i possibili stati di una richiesta di scambio turno.
 *
 * Condiviso tra US14, US12 e US16.
 */
public enum StatoScambio {

    // Il collega deve ancora rispondere alla proposta.
    IN_ATTESA_COLLEGA,

    // Il collega ha rifiutato la proposta.
    RIFIUTATO_COLLEGA,

    // Il collega ha accettato e si attende il caposala.
    IN_ATTESA_CAPOSALA,

    // Lo scambio richiede la valutazione del titolare.
    IN_ATTESA_TITOLARE,

    // Lo scambio è stato approvato e il piano aggiornato.
    APPROVATO,

    // Il responsabile ha rifiutato lo scambio.
    RIFIUTATO,

    // Il termine per effettuare lo scambio è trascorso.
    SCADUTO,

    // La richiesta è stata annullata.
    ANNULLATO
}