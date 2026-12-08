package it.disagili.turnogiusto.model;

import java.time.LocalDateTime;

/** Periodo effettivo: inizio incluso, fine esclusa. Non rappresenta una richiesta in attesa. */
public record Assenza(int dipendenteId, LocalDateTime inizio, LocalDateTime fine,
                      TipoAssenza tipo, int riferimentoId) {
    public Assenza {
        if (dipendenteId <= 0 || riferimentoId <= 0) {
            throw new IllegalArgumentException("Dipendente e richiesta di origine sono obbligatori.");
        }
        verificaPeriodo(inizio, fine);
        if (tipo == null) throw new IllegalArgumentException("Il tipo di assenza è obbligatorio.");
    }

    public static void verificaPeriodo(LocalDateTime inizio, LocalDateTime fine) {
        if (inizio == null || fine == null || !fine.isAfter(inizio)) {
            throw new IllegalArgumentException("Indica un periodo con fine successiva all'inizio.");
        }
    }

    public boolean siSovrappone(LocalDateTime da, LocalDateTime a) {
        verificaPeriodo(da, a);
        return inizio.isBefore(a) && fine.isAfter(da);
    }
}
