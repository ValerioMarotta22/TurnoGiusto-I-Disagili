package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaAssenzaRepository;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.LocalDate;
import java.time.Clock;
import java.util.List;
import java.util.Objects;

/** US10: l'identita viene dall'account, mai da un ID selezionabile nella schermata. */
public class RichiestaAssenzaService {
    private final RichiestaAssenzaRepository repository;
    private final Clock orologio;
    public RichiestaAssenzaService() { this(new RichiestaAssenzaRepository()); }
    public RichiestaAssenzaService(RichiestaAssenzaRepository repository) {
        this(repository, Clock.systemDefaultZone());
    }

    /** Orologio esplicito nei test: le verifiche sulle date non dipendono dal giorno di esecuzione. */
    public RichiestaAssenzaService(RichiestaAssenzaRepository repository, Clock orologio) {
        this.repository = Objects.requireNonNull(repository);
        this.orologio = Objects.requireNonNull(orologio);
    }

    public int invia(Utente utente, TipoAssenza tipo, LocalDateTime inizio, LocalDateTime fine, String motivo)
            throws SQLException {
        richiediDipendente(utente);
        var richiesta = new RichiestaAssenza(0, utente.dipendenteId(), utente.nome(), tipo,
                inizio, fine, motivo, StatoRichiestaAssenza.IN_ATTESA, "");
        verificaDataNonPassata(richiesta.inizio());
        return repository.inserisci(richiesta);
    }

    public List<RichiestaAssenza> mieRichieste(Utente utente) throws SQLException {
        richiediDipendente(utente);
        return repository.trovaPerDipendente(utente.dipendenteId());
    }

    /** Cambia descrizione e periodo; una richiesta rifiutata torna in attesa, con lo stesso ID e tipo. */
    public void modifica(Utente utente, int id, LocalDateTime inizio, LocalDateTime fine, String motivo)
            throws SQLException {
        richiediDipendente(utente);
        verificaId(id);
        RichiestaAssenza attuale = repository.trovaPerId(id, utente.dipendenteId())
                .orElseThrow(this::nonModificabile);
        if (attuale.stato() == StatoRichiestaAssenza.APPROVATA) throw nonModificabile();
        // Riusa le stesse validazioni dell'invio, incluse le giornate intere per le ferie.
        var modificata = new RichiestaAssenza(id, utente.dipendenteId(), utente.nome(), attuale.tipo(),
                inizio, fine, motivo, StatoRichiestaAssenza.IN_ATTESA, "");
        verificaDataNonPassata(modificata.inizio());
        if (!repository.modificaSeNonApprovata(modificata)) throw nonModificabile();
    }

    public void elimina(Utente utente, int id) throws SQLException {
        richiediDipendente(utente);
        verificaId(id);
        if (!repository.eliminaSeNonApprovata(id, utente.dipendenteId())) throw nonModificabile();
    }

    // Si controlla la data (oggi e ammesso), sia all'invio sia alla modifica/reinvio.
    private void verificaDataNonPassata(LocalDateTime inizio) {
        if (inizio.toLocalDate().isBefore(LocalDate.now(orologio))) {
            throw new IllegalArgumentException("Non puoi richiedere ferie o permessi per una data passata. Scegli oggi o una data futura.");
        }
    }

    private void verificaId(int id) {
        if (id <= 0) throw new IllegalArgumentException("Seleziona una richiesta.");
    }

    private IllegalStateException nonModificabile() {
        return new IllegalStateException("La richiesta è già approvata oppure non è disponibile. Aggiorna l'elenco.");
    }

    private void richiediDipendente(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.LE_MIE_RICHIESTE)) {
            throw new SecurityException("Questa funzione è riservata ai dipendenti.");
        }
    }
}
