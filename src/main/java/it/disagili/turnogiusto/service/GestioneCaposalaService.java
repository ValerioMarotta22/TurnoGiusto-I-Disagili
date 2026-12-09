package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AccessoServizioCaposala;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.TipoUtente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.model.Servizio;
import it.disagili.turnogiusto.repository.GestioneCaposalaRepository;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Objects;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Regole della gestione caposala US23.
 * La richiesta del codice usa il repository; verificaAccesso resta una regola
 * in memoria. Il repository dei certificati ripete l'autorizzazione a ogni
 * lettura e al salvataggio di un commento; US23 non modifica lo stato US15.
 */
public class GestioneCaposalaService {
    private final GestioneCaposalaRepository repository;
    private final Clock orologio;
    private final it.disagili.turnogiusto.repository.CertificatiCaposalaRepository certificati;

    public GestioneCaposalaService() {
        this(new GestioneCaposalaRepository());
    }

    public GestioneCaposalaService(GestioneCaposalaRepository repository) {
        this(repository, Clock.system(ZoneId.of("Europe/Rome")));
    }

    /**
     * Nell'app usiamo l'ora italiana.
     * Nei test possiamo fornire un orologio fisso per verificare
     * precisamente il momento in cui il servizio termina.
     */
    public GestioneCaposalaService(
            GestioneCaposalaRepository repository,
            Clock orologio
    ) {
        this(repository, orologio, new it.disagili.turnogiusto.repository.CertificatiCaposalaRepository());
    }

    /** Dipendenze esplicite: i test sostituiscono il database senza cambiare le regole. */
    public GestioneCaposalaService(GestioneCaposalaRepository repository, Clock orologio,
            it.disagili.turnogiusto.repository.CertificatiCaposalaRepository certificati) {
        this.repository = Objects.requireNonNull(repository);
        this.certificati = Objects.requireNonNull(certificati);
        this.orologio = Objects.requireNonNull(orologio)
                .withZone(ZoneId.of("Europe/Rome"));
    }

    /** L'identita del caposala deriva sempre dalla sessione, mai dalla tabella grafica. */
    private static int dipendente(Utente utente) {
        if (utente == null || utente.tipo() != TipoUtente.DIPENDENTE)
            throw new IllegalArgumentException("Accedi con il tuo account dipendente.");
        return utente.dipendenteId();
    }

    public java.util.List<it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.Riepilogo>
            certificati(Utente utente, String codice) throws SQLException {
        return certificati.elenco(codice, dipendente(utente));
    }

    /** L'elenco usa il piano salvato e lo stesso codice personale dei certificati. */
    public java.util.List<GestioneCaposalaRepository.CollegaServizio> colleghi(Utente utente, String codice)
            throws SQLException {
        return repository.colleghi(codice, dipendente(utente));
    }

    public it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.Dettaglio
            dettaglioCertificato(Utente utente, String codice, int id) throws SQLException {
        return certificati.dettaglio(codice, dipendente(utente), id);
    }

    public void commenta(Utente utente, String codice, int id, String testo) throws SQLException {
        // Consultare senza scrivere resta consentito; questa azione aggiunge solo una nota.
        // Il repository verifica VALIDATO e autorizzazione nella stessa transazione.
        certificati.aggiungiCommento(codice, dipendente(utente), id, testo);
    }
    /**
     * Decide se mostrare la voce Gestione caposala.
     *
     * La verifica riguarda il dipendente della sessione:
     * basta un incarico confermato in un servizio non terminato.
     * Non serve avere già generato il codice.
     */
    public boolean puoVedereGestioneCaposala(Utente utente)
            throws SQLException {

        // Per titolare o sessione assente il menu resta nascosto,
        // senza interrogare il database.
        if (utente == null || utente.tipo() != TipoUtente.DIPENDENTE) {
            return false;
        }

        return repository.haServiziComeCaposala(
                utente.dipendenteId()
        );
    }

    /**
     * Da chiamare per mostrare il codice accanto a "Sei il caposala".
     * L'ID viene dalla sessione: il modulo non sceglie il proprietario del codice.
     * Il repository verifica l'incarico salvato e restituisce il codice stabile.
     */
    public AccessoServizioCaposala ottieniCodice(Utente utente, LocalDate giorno, Servizio servizio)
            throws SQLException {
        if (utente == null || utente.tipo() != TipoUtente.DIPENDENTE) {
            throw new IllegalArgumentException("Accedi con il tuo account dipendente.");
        }
        Objects.requireNonNull(giorno, "Il giorno è obbligatorio.");
        Objects.requireNonNull(servizio, "Il servizio è obbligatorio.");
        return repository.ottieniOCreaAccesso(utente.dipendenteId(), giorno, servizio);
    }

    /**
     * Verifica il codice inserito nella schermata Gestione caposala.
     *
     * Il repository controlla sul database che il codice appartenga
     * al dipendente e che l'incarico sia ancora confermato,
     * con il dipendente presente nel servizio.
     */
    public AccessoServizioCaposala accedi(
            Utente utente,
            String codiceInserito
    ) throws SQLException {
        // L'identità proviene dalla sessione dell'applicazione,
        // non da un identificativo digitato nella schermata.
        if (utente == null || utente.tipo() != TipoUtente.DIPENDENTE) {
            throw new IllegalArgumentException(
                    "Accedi con il tuo account dipendente."
            );
        }

        if (codiceInserito == null || codiceInserito.isBlank()) {
            throw new IllegalArgumentException(
                    "Inserisci il codice del servizio."
            );
        }

        // La lettura verifica l'incarico attuale:
        // conoscere un vecchio codice non basta per entrare.
        return repository.trovaAccesso(
                codiceInserito.strip(),
                utente.dipendenteId()
        ).orElseThrow(() -> new IllegalArgumentException(
                "Codice non valido oppure incarico non più disponibile."
        ));
    }


    /**
     * Verifica identita, codice e incarico nel piano ricevuto.
     * Accesso e piano devono provenire dalle letture del sistema, non da campi
     * compilati dall'utente. Il risultato non costituisce un permesso permanente:
     * un incarico puo essere rimosso o trasferito dopo questa verifica.
     */
    public AccessoServizioCaposala verificaAccesso(
            Utente utente, String codiceInserito,
            AccessoServizioCaposala accesso, PianoSettimanale piano) {
        if (utente == null || utente.tipo() != TipoUtente.DIPENDENTE) {
            throw new IllegalArgumentException("Accedi con il tuo account dipendente.");
        }
        if (codiceInserito == null || codiceInserito.isBlank()) {
            throw new IllegalArgumentException("Inserisci il codice del servizio.");
        }

        // Si confronta l'ID anagrafico del dipendente, non l'ID dell'account.
        // Lo stesso messaggio non rivela se il codice appartenga a un collega.
        if (accesso == null
                || !accesso.codice().equals(codiceInserito.strip())
                || accesso.dipendenteId() != utente.dipendenteId()) {
            throw new IllegalArgumentException("Codice non valido per il tuo account.");
        }
        if (piano == null) {
            throw new IllegalArgumentException("Il piano del servizio non è disponibile.");
        }

        // Data e servizio distinguono pranzo e cena e i servizi di giorni diversi.
        // La cena si identifica con il giorno di inizio, anche oltre mezzanotte.
        boolean incaricoConfermato = piano.caposala().stream().anyMatch(incarico ->
                incarico.giorno().equals(accesso.giorno())
                        && incarico.servizio() == accesso.servizio()
                        && incarico.dipendenteId() == accesso.dipendenteId()
                        && incarico.confermato());

        // Il piano puo conservare un incarico non piu valido per mostrarne l'avviso.
        // Se la persona e stata rimossa dal servizio, il codice non deve farla entrare.
        boolean presenteNelServizio = piano.turni().stream()
                .filter(turno -> turno.inizio().toLocalDate().equals(accesso.giorno())
                        && turno.servizio() == accesso.servizio())
                .flatMap(turno -> turno.assegnazioni().stream())
                .anyMatch(assegnazione -> assegnazione.dipendenteId() == accesso.dipendenteId());

        if (!incaricoConfermato || !presenteNelServizio) {
            throw new IllegalArgumentException(
                    "Non risulti caposala confermato e assegnato a questo servizio.");
        }

        // Il servizio comprende più ruoli con orari differenti.
        // La scadenza coincide con la fine più tarda delle sue righe.
        LocalDateTime fineServizio = piano.turni().stream()
                .filter(turno ->
                        turno.inizio().toLocalDate().equals(accesso.giorno())
                                && turno.servizio() == accesso.servizio()
                )
                .map(turno -> turno.fine())
                .max(LocalDateTime::compareTo)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Il servizio non è più presente nel piano."
                ));

        LocalDateTime adesso = LocalDateTime.now(orologio);

        // Accesso consentito prima della fine, negato dalla fine compresa.
        // Una cena che termina dopo mezzanotte usa la data del giorno successivo.
        if (!adesso.isBefore(fineServizio)) {
            throw new IllegalArgumentException(
                    "Il servizio è terminato: il codice non è più valido."
            );
        }

        return accesso;
    }
}
