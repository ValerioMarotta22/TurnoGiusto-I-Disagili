package it.disagili.turnogiusto.model;

import java.util.Objects;

/**
 * Un certificato salvato, accompagnato dai dati necessari
 * per mostrarlo e identificarlo nella gestione del caposala.
 *
 * Ogni proroga ha un proprio certificatoId, mentre mantiene
 * il richiestaId della richiesta iniziale.
 *
 * Periodo, PDF, stato e nota sono contenuti nel modello
 * CertificatoMalattia già utilizzato da US17.
 */
public record CertificatoDaControllare(
        int certificatoId,
        int richiestaId,
        int dipendenteId,
        String nomeDipendente,
        String titoloRichiesta,
        CertificatoMalattia certificato
) {

    /**
     * Verifica la completezza dei dati ricevuti dal repository.
     * Non legge il database e non modifica lo stato del certificato.
     */
    public CertificatoDaControllare {
        if (certificatoId <= 0) {
            throw new IllegalArgumentException(
                    "L'identificativo del certificato deve essere positivo."
            );
        }

        if (richiestaId <= 0) {
            throw new IllegalArgumentException(
                    "L'identificativo della richiesta deve essere positivo."
            );
        }

        if (dipendenteId <= 0) {
            throw new IllegalArgumentException(
                    "L'identificativo del dipendente deve essere positivo."
            );
        }

        if (nomeDipendente == null || nomeDipendente.isBlank()) {
            throw new IllegalArgumentException(
                    "Il nome del dipendente è obbligatorio."
            );
        }

        if (titoloRichiesta == null || titoloRichiesta.isBlank()) {
            throw new IllegalArgumentException(
                    "Il titolo della richiesta è obbligatorio."
            );
        }

        nomeDipendente = nomeDipendente.strip();
        titoloRichiesta = titoloRichiesta.strip();

        Objects.requireNonNull(
                certificato, "Il certificato è obbligatorio."
        );
    }

    /**
     * Indica se lo stato consente il controllo preliminare.
     *
     * Serve alla schermata per abilitare i pulsanti.
     * Non autorizza da solo il salvataggio: il service dovrà
     * verificare il caposala e rileggere lo stato dal database,
     * perché un altro caposala potrebbe averlo già controllato.
     */
    public boolean daControllare() {
        return certificato.stato() == StatoCertificato.INVIATO;
    }
}