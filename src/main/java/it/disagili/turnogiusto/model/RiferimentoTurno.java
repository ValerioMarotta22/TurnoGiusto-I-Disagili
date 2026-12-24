package it.disagili.turnogiusto.model;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * Identifica un turno coinvolto in una richiesta di scambio.
 *
 * Conserva le caratteristiche del turno originale anche quando
 * il piano viene nuovamente salvato e gli ID cambiano.
 *
 * Utilizzato da US12, US14 e US16.
 */
public record RiferimentoTurno(
        Servizio servizio,
        Ruolo ruolo,
        LocalDateTime inizio,
        LocalDateTime fine
) {

    /**
     * Controlla che il riferimento contenga tutti
     * i dati necessari e un intervallo valido.
     */
    public RiferimentoTurno {

        Objects.requireNonNull(servizio,
                "Il servizio è obbligatorio.");

        Objects.requireNonNull(ruolo,
                "Il ruolo è obbligatorio.");

        Objects.requireNonNull(inizio,
                "L'orario di inizio è obbligatorio.");

        Objects.requireNonNull(fine,
                "L'orario di fine è obbligatorio.");

        if (!fine.isAfter(inizio)) {
            throw new IllegalArgumentException(
                    "La fine del turno deve essere successiva all'inizio."
            );
        }
    }

    /**
     * Crea un riferimento partendo da un turno
     * già presente nel piano settimanale.
     */
    public static RiferimentoTurno daTurno(Turno turno) {

        Objects.requireNonNull(turno,
                "Il turno è obbligatorio.");

        return new RiferimentoTurno(
                turno.servizio(),
                turno.ruolo(),
                turno.inizio(),
                turno.fine()
        );
    }

    /**
     * Verifica se un turno del piano attuale corrisponde
     * al turno originale della richiesta di scambio.
     */
    public boolean corrispondeA(Turno turno) {

        return turno != null
                && servizio == turno.servizio()
                && ruolo == turno.ruolo()
                && inizio.equals(turno.inizio())
                && fine.equals(turno.fine());
    }
}