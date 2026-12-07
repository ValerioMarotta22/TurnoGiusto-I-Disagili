package it.disagili.turnogiusto.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Indica il dipendente scelto come caposala per un giorno e un servizio.
 *
 * Non è una nuova assegnazione lavorativa: il dipendente deve essere
 * già presente tra i camerieri del servizio e continua a occupare
 * un solo posto nel fabbisogno.
 */
public record AssegnazioneCaposala(
        LocalDate giorno,
        Servizio servizio,
        int dipendenteId,
        boolean confermato
) {

    /**
     * Mantiene compatibili le scelte manuali già implementate:
     * quando il titolare sceglie una persona, l'incarico è confermato.
     *
     * Il generatore userà invece il costruttore con quattro argomenti,
     * passando false per creare una proposta.
     */
    public AssegnazioneCaposala(
            LocalDate giorno,
            Servizio servizio,
            int dipendenteId
    ) {
        this(giorno, servizio, dipendenteId, true);
    }

    public AssegnazioneCaposala {
        Objects.requireNonNull(giorno, "Il giorno del servizio è obbligatorio.");
        Objects.requireNonNull(servizio, "Il servizio è obbligatorio.");

        if (dipendenteId <= 0) {
            throw new IllegalArgumentException(
                    "Il caposala deve essere un dipendente registrato."
            );
        }
    }
}
