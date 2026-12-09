package it.disagili.turnogiusto.model;

import java.util.Objects;
import java.time.LocalDate;

/**
 * Identifica l'accesso di un caposala a uno specifico servizio.
 *
 * Il giorno è quello del piano: una cena che termina dopo
 * mezzanotte appartiene comunque al giorno in cui inizia.
 *
 * Il codice individua il servizio, ma non basta per autorizzare
 * l'accesso: il service dovrà verificare anche il dipendente
 * autenticato e l'incarico di caposala ancora assegnato.
 */
public record AccessoServizioCaposala(
        String codice,
        int dipendenteId,
        LocalDate giorno,
        Servizio servizio
) {
    /**
     * Verifica che i dati dell'accesso siano completi.
     * L'effettiva autorizzazione del dipendente sarà
     * controllata dal service, confrontandola con il piano.
     */
    public AccessoServizioCaposala {
        if (codice == null || codice.isBlank()) {
            throw new IllegalArgumentException(
                    "Il codice del servizio è obbligatorio."
            );
        }

        // Rimuove gli spazi esterni introdotti copiando il codice.
        codice = codice.strip();

        if (dipendenteId <= 0) {
            throw new IllegalArgumentException(
                    "L'identificativo del dipendente deve essere positivo."
            );
        }

        Objects.requireNonNull(
                giorno, "Il giorno del servizio è obbligatorio."
        );

        Objects.requireNonNull(
                servizio, "Il tipo di servizio è obbligatorio."
        );
    }
}