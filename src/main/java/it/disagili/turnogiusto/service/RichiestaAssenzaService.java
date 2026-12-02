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

    /** Cambia descrizione e periodo; il tipo resta quello della richiesta salvata. */
    public void modifica(Utente utente, int id, LocalDateTime inizio, LocalDateTime fine, String motivo)
            throws SQLException {
        richiediDipendente(utente);
        verificaId(id);
        RichiestaAssenza attuale = repository.trovaPerId(id, utente.dipendenteId())
                .orElseThrow(this::nonModificabile);
        if (attuale.stato() != StatoRichiestaAssenza.IN_ATTESA) throw nonModificabile();
        // Riusa le stesse validazioni dell'invio, incluse le giornate intere per le ferie.
        var modificata = new RichiestaAssenza(id, utente.dipendenteId(), utente.nome(), attuale.tipo(),
                inizio, fine, motivo, StatoRichiestaAssenza.IN_ATTESA, "");
        if (!repository.modificaSeInAttesa(modificata)) throw nonModificabile();
    }

    public void elimina(Utente utente, int id) throws SQLException {
        richiediDipendente(utente);
        verificaId(id);
        if (!repository.eliminaSeInAttesa(id, utente.dipendenteId())) throw nonModificabile();
    }

    private void verificaId(int id) {
        if (id <= 0) throw new IllegalArgumentException("Seleziona una richiesta.");
    }

    private IllegalStateException nonModificabile() {
        return new IllegalStateException("La richiesta non è più in attesa oppure non è disponibile. Aggiorna l'elenco.");
    }

    private void richiediDipendente(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.LE_MIE_RICHIESTE)) {
            throw new SecurityException("Questa funzione è riservata ai dipendenti.");
        }
    }
}
