package it.disagili.turnogiusto.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DayOfWeek;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

/** Un posto del piano salvato. Gli ID distinguono anche un piano rigenerato a parità di orario. */
public record PostoAssegnato(int assegnazioneId, int turnoId, int dipendenteId, String nome,
                             Ruolo ruolo, Servizio servizio, LocalDateTime inizio, LocalDateTime fine,
                             int postiRichiesti, boolean assente, boolean caposala) {
    public PostoAssegnato {
        Objects.requireNonNull(ruolo);
        Objects.requireNonNull(servizio);
        if (assegnazioneId <= 0 || turnoId <= 0 || dipendenteId <= 0 || nome == null || nome.isBlank()
                || !fine.isAfter(inizio) || postiRichiesti < 0) {
            throw new IllegalArgumentException("Assegnazione del piano incompleta o non valida.");
        }
    }

    /** Anche la cena che termina il lunedì appartiene alla settimana in cui inizia. */
    public LocalDate lunedi() {
        return inizio.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
