package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.repository.AssenzaRepository;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** API interna condivisa: i service chiamanti verificano i permessi e l'esito della richiesta. */
public class AssenzaService {
    private final AssenzaRepository repository;

    public AssenzaService() { this(new AssenzaRepository()); }

    public AssenzaService(AssenzaRepository repository) { this.repository = Objects.requireNonNull(repository); }

    public List<Assenza> trovaNelPeriodo(LocalDateTime inizio, LocalDateTime fine) throws SQLException {
        Assenza.verificaPeriodo(inizio, fine);
        return repository.trovaNelPeriodo(inizio, fine);
    }

    public List<Assenza> trovaPerDipendente(int dipendenteId, LocalDateTime inizio, LocalDateTime fine)
            throws SQLException {
        if (dipendenteId <= 0) throw new IllegalArgumentException("Dipendente non valido.");
        return trovaNelPeriodo(inizio, fine).stream().filter(a -> a.dipendenteId() == dipendenteId).toList();
    }

    public boolean disponibile(int dipendenteId, LocalDateTime inizio, LocalDateTime fine) throws SQLException {
        return trovaPerDipendente(dipendenteId, inizio, fine).isEmpty();
    }

    /** Valerio potra usare la stessa connessione della validazione medica, prima del commit. */
    public void registra(Connection connessione, Assenza assenza) throws SQLException {
        if (connessione.getAutoCommit()) {
            throw new IllegalStateException("Registra l'assenza nella transazione della richiesta.");
        }
        repository.inserisci(connessione, Objects.requireNonNull(assenza));
    }
}
