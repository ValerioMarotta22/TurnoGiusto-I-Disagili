package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaAssenzaRepository;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/** US10: l'identita viene dall'account, mai da un ID selezionabile nella schermata. */
public class RichiestaAssenzaService {
    private final RichiestaAssenzaRepository repository;
    public RichiestaAssenzaService() { this(new RichiestaAssenzaRepository()); }
    public RichiestaAssenzaService(RichiestaAssenzaRepository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    public int invia(Utente utente, TipoAssenza tipo, LocalDateTime inizio, LocalDateTime fine, String motivo)
            throws SQLException {
        richiediDipendente(utente);
        var richiesta = new RichiestaAssenza(0, utente.dipendenteId(), utente.nome(), tipo,
                inizio, fine, motivo, StatoRichiestaAssenza.IN_ATTESA, "");
        return repository.inserisci(richiesta);
    }

    public List<RichiestaAssenza> mieRichieste(Utente utente) throws SQLException {
        richiediDipendente(utente);
        return repository.trovaPerDipendente(utente.dipendenteId());
    }

    private void richiediDipendente(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.LE_MIE_RICHIESTE)) {
            throw new SecurityException("Questa funzione è riservata ai dipendenti.");
        }
    }
}
