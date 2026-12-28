package it.disagili.turnogiusto.model;

import java.time.LocalDate;

/**
 * US16 - Rappresenta i criteri di ricerca
 * dello storico degli scambi di turno.
 *
 * Ogni filtro è facoltativo.
 * Un valore null indica che il relativo
 * criterio di ricerca non viene applicato.
 */
public record FiltroStoricoScambi(

        Integer dipendenteId,

        LocalDate dataInizio,

        LocalDate dataFine,

        Servizio servizio,

        StatoScambio stato,

        Integer responsabileId,

        // true = almeno un caposala, false = solo ordinari, null = tutti.
        Boolean coinvolgeCaposala

) {

    /** Il costruttore compatto verifica soltanto i criteri scelti dal titolare. */
    public FiltroStoricoScambi {
        if (dipendenteId != null && dipendenteId <= 0) {
            throw new IllegalArgumentException("Identificativo del dipendente non valido.");
        }

        // Il responsabile è identificato dall'account che ha registrato la decisione.
        if (responsabileId != null && responsabileId <= 0) {
            throw new IllegalArgumentException("Identificativo del responsabile non valido.");
        }

        // Entrambi gli estremi sono inclusi. Due date uguali indicano un solo giorno.
        if (dataInizio != null && dataFine != null && dataFine.isBefore(dataInizio)) {
            throw new IllegalArgumentException("La data di fine non può precedere quella di inizio.");
        }
    }

    /** Usato all'apertura dello storico e quando il titolare sceglie Azzera filtri. */
    public static FiltroStoricoScambi senzaFiltri() {
        return new FiltroStoricoScambi(null, null, null, null, null, null, null);
    }
}
