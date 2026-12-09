package it.disagili.turnogiusto.model;

/**
 * Stati di un certificato di malattia (US17, US23, US15).
 * Il titolare decide appena il certificato e' inviato, senza aspettare il caposala: per questo non ci
 * sono stati intermedi. Il controllo del caposala non cambia lo stato: aggiunge solo un commento
 * (tabella {@code commento_certificato}), che il titolare legge accanto al documento.
 */
public enum StatoCertificato {
    INVIATO, VALIDATO, RIFIUTATO
}
