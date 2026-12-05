package it.disagili.turnogiusto.support;

import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.repository.AssenzaRepository;
import it.disagili.turnogiusto.service.AssenzaService;
import java.time.LocalDateTime;
import java.util.List;

/** Sostituisce solo la lettura JDBC nei test dell'algoritmo. */
public final class AssenzeInMemoria {
    private AssenzeInMemoria() { }

    public static AssenzaService service(Assenza... assenze) {
        return new AssenzaService(new AssenzaRepository() {
            @Override public List<Assenza> trovaNelPeriodo(LocalDateTime inizio, LocalDateTime fine) {
                return List.of(assenze).stream().filter(a -> a.siSovrappone(inizio, fine)).toList();
            }
        });
    }
}
