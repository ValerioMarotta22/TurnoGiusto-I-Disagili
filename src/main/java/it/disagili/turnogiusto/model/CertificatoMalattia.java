package it.disagili.turnogiusto.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Un singolo certificato: periodo coperto, nome del file e contenuto.
 *
 * Ogni proroga avrà un proprio certificato, senza sovrascrivere
 * quello precedente. Le date del periodo sono entrambe comprese.
 */
public record CertificatoMalattia(
        LocalDate dataInizio,
        LocalDate dataFine,
        String nomeFile,
        byte[] contenutoPdf
) {

    public CertificatoMalattia {
        Objects.requireNonNull(
                dataInizio, "La data di inizio è obbligatoria."
        );
        Objects.requireNonNull(
                dataFine, "La data di fine è obbligatoria."
        );

        if (dataFine.isBefore(dataInizio)) {
            throw new IllegalArgumentException(
                    "La data di fine non può precedere la data di inizio."
            );
        }

        if (nomeFile == null || nomeFile.isBlank()) {
            throw new IllegalArgumentException(
                    "Il nome del documento è obbligatorio."
            );
        }

        if (contenutoPdf == null || contenutoPdf.length == 0) {
            throw new IllegalArgumentException(
                    "Il documento allegato non può essere vuoto."
            );
        }

        nomeFile = nomeFile.strip();

        // Il nome deve rispettare il limite della colonna VARCHAR(255).
        if (nomeFile.codePointCount(0, nomeFile.length()) > 255) {
            throw new IllegalArgumentException(
                    "Il nome del documento non può superare 255 caratteri."
            );
        }

        // Conserviamo una copia: modificare l'array originale
        // non deve alterare il documento dentro questo oggetto.
        contenutoPdf = contenutoPdf.clone();
    }

    /**
     * Restituisce una copia del documento, per impedire che chi
     * lo legge possa modificare il contenuto conservato nel record.
     */
    @Override
    public byte[] contenutoPdf() {
        return contenutoPdf.clone();
    }
}