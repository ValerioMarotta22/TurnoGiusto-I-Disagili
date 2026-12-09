package it.disagili.turnogiusto.model;

/**
 * Stati di un certificato di malattia (US17, US23, US15).
 * Il titolare decide appena il certificato e' inviato, senza aspettare il caposala: per questo non ci
 * sono stati intermedi. Il controllo del caposala non cambia lo stato, ma lascia {@code controllato_da}
 * e la nota sul certificato.
 */
public enum StatoCertificato {
    INVIATO, VALIDATO, RIFIUTATO
}
