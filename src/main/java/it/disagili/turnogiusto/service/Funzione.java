package it.disagili.turnogiusto.service;

/** Le sezioni dell'applicazione a cui l'accesso e' controllato. Chi puo' usarle lo decide Autorizzazioni. */
public enum Funzione {
    /** Registrazione dei dipendenti e dei loro contratti (US-01, US-02). */
    GESTIONE_DIPENDENTI,
    /** Disponibilita' dei part-time viste dal titolare (US-03, US-04). */
    DISPONIBILITA_PART_TIME,
    /** Quante persone servono per ruolo, giorno e servizio (US-05). */
    FABBISOGNO,
    /** Generazione automatica del piano settimanale (US-06A). */
    GENERA_PIANO,
    /** Modifica del piano settimanale (US-06B). */
    MODIFICA_PIANO,
    /** Sostituzioni sul piano salvato e autorizzazione degli straordinari (US13A/B). */
    SOSTITUZIONI,
    /** Le proprie fasce di disponibilita' (solo i dipendenti part-time). */
    LE_MIE_DISPONIBILITA,
    /** I propri turni della settimana. */
    I_MIEI_TURNI,
    /** Accesso US23: l'incarico effettivo viene verificato dal service. */
    GESTIONE_CAPOSALA,
    /** Invio e storico personale dei certificati di malattia (US17). */
    LE_MIE_RICHIESTE_MALATTIA,
    /** Confronto dei turni serali e nel weekend tra i dipendenti (US-20). */
    CONFRONTO_EQUITA,
    /** Invio e consultazione delle proprie richieste ferie/permessi (US10). */
    LE_MIE_RICHIESTE,
    /** Approvazione o rifiuto delle richieste da parte del titolare (US11). */
    VALUTA_RICHIESTE,
    /** Validazione o rifiuto dei certificati medici da parte del titolare (US15). */
    VALIDA_CERTIFICATI,
    /** Decisioni riservate al titolare quando esce un caposala (US12). */
    VALUTA_SCAMBI_CAPOSALA,
    /** Richiesta di scambio al collega e risposta (US14). */
    SCAMBI_TURNO,
    /** Ore lavorate dai dipendenti (US21). */
    ORE_LAVORATE,
    /** Retribuzioni del mese e resoconto per il consulente del lavoro (US18, US19). */
    RIEPILOGO_RETRIBUZIONI
}
