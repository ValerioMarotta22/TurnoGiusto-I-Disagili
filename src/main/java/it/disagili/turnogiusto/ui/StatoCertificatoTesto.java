package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.StatoCertificato;

/** Le parole con cui lo stato di un certificato compare a dipendente e titolare (US17, US15, US23). */
final class StatoCertificatoTesto {
    private StatoCertificatoTesto() {
    }

    static String di(StatoCertificato stato) {
        if (stato == null) return "—";
        return switch (stato) {
            case INVIATO -> "Inviato";
            case DA_CORREGGERE -> "Da correggere";
            case DA_VALIDARE -> "Da validare";
            case VALIDATO -> "Validato";
            case RIFIUTATO -> "Rifiutato";
        };
    }
}
