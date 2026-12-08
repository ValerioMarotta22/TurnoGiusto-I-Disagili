package it.disagili.turnogiusto.model;

import java.util.List;

/**
 * Raggruppa i certificati relativi alla stessa richiesta di malattia.
 *
 * Il primo certificato documenta il periodo iniziale.
 * Le eventuali proroghe saranno aggiunte senza eliminare i precedenti.
 *
 * Identificativo della richiesta, data di invio e stato saranno
 * affrontati nei passaggi dedicati al salvataggio e all'integrazione.
 */
public record RichiestaMalattia(
        int dipendenteId,
        String titolo,
        List<CertificatoMalattia> certificati
) {

    public RichiestaMalattia {
        if (dipendenteId <= 0) {
            throw new IllegalArgumentException(
                    "Il dipendente deve avere un identificativo valido."
            );
        }

        if (titolo == null || titolo.isBlank()) {
            throw new IllegalArgumentException(
                    "Inserisci un titolo per la richiesta."
            );
        }

        if (certificati == null || certificati.isEmpty()) {
            throw new IllegalArgumentException(
                    "La richiesta deve contenere almeno un certificato."
            );
        }

        if (certificati.stream().anyMatch(certificato -> certificato == null)) {
            throw new IllegalArgumentException(
                    "La lista non può contenere certificati mancanti."
            );
        }

        titolo = titolo.strip();

        // Contiamo i caratteri Unicode, in modo coerente con VARCHAR(200).
        if (titolo.codePointCount(0, titolo.length()) > 200) {
            throw new IllegalArgumentException(
                    "Il titolo non può superare 200 caratteri."
            );
        }


        // Conserviamo una lista non modificabile e indipendente
        // dalla lista ricevuta: lo storico non deve cambiare dall'esterno.
        certificati = List.copyOf(certificati);
    }
}