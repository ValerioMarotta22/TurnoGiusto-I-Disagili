package it.disagili.turnogiusto.model;

import java.time.Duration;
import java.util.Objects;

/** Anteprima immutabile. Il titolare conferma il sostituto e gli eventuali minuti extra indicati. */
public record PropostaSostituzione(PostoAssegnato posto, int sostitutoId, String nomeSostituto,
                                   long minutiPrima, long limiteMinuti) {
    public PropostaSostituzione {
        Objects.requireNonNull(posto);
        if (sostitutoId <= 0 || sostitutoId == posto.dipendenteId()
                || nomeSostituto == null || nomeSostituto.isBlank() || minutiPrima < 0 || limiteMinuti <= 0) {
            throw new IllegalArgumentException("Dati della sostituzione non validi.");
        }
    }

    public long minutiDopo() {
        return minutiPrima + Duration.between(posto.inizio(), posto.fine()).toMinutes();
    }

    /** Se il monte ore era già superato, non addebitiamo di nuovo l'eccedenza precedente. */
    public long minutiStraordinario() {
        return Math.max(0, minutiDopo() - limiteMinuti) - Math.max(0, minutiPrima - limiteMinuti);
    }
}
