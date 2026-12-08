package it.disagili.turnogiusto.model;

/** Stati condivisi US17/US23/US15. Le transizioni saranno gestite dai rispettivi service. */
public enum StatoCertificato {
    INVIATO, DA_CORREGGERE, DA_VALIDARE, VALIDATO, RIFIUTATO
}
