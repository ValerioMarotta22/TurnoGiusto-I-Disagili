package it.disagili.turnogiusto.service;
import it.disagili.turnogiusto.model.CertificatoMalattia;


import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.model.TipoUtente;
import java.time.Clock;
import java.time.LocalDateTime;
import java.sql.SQLException;
import it.disagili.turnogiusto.repository.RichiestaMalattiaRepository;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;
import it.disagili.turnogiusto.model.RichiestaMalattia;
import java.util.List;
import java.util.ArrayList;

/**
 * Gestisce le regole delle richieste di malattia.
 *
 * Verifica periodi e allegati del certificato iniziale e delle proroghe.
 * Coordina anche il salvataggio transazionale della richiesta iniziale.
 */
public class RichiestaMalattiaService {

    // Limite iniziale per evitare allegati troppo grandi.
    // Vale per ogni certificato, comprese le proroghe.
    private static final int DIMENSIONE_MASSIMA_PDF = 5 * 1024 * 1024;
    private final Clock orologio;
    private final RichiestaMalattiaRepository repository;

    public RichiestaMalattia dettaglio(Utente utente, int richiestaId) throws SQLException {
        return repository.trovaPersonale(richiestaId, verificaDipendente(utente));
    }

    /** Lo stesso controllo sara ripetuto al salvataggio, dopo la rilettura bloccante. */
    public boolean prorogaDisponibile(RichiestaMalattia richiesta) {
        var fine = richiesta.certificati().stream().map(CertificatoMalattia::dataFine)
                .max(LocalDate::compareTo).orElseThrow();
        var oggi = LocalDate.now(orologio);
        return !oggi.isBefore(fine) && java.time.temporal.ChronoUnit.DAYS.between(fine, oggi) <= 1;
    }

    public int inviaProroga(Utente utente, int richiestaId, CertificatoMalattia proroga) throws SQLException {
        int dipendente = verificaDipendente(utente);
        repository.aggiungiProroga(richiestaId, dipendente, proroga, LocalDateTime.now(orologio), corrente -> {
            verificaProprietario(utente, corrente);
            verificaProroga(corrente, proroga);
        });
        return richiestaId;
    }

    /** Il chiamante passa la sessione, mai un ID scelto nel modulo. */
    public List<RichiestaMalattiaRepository.Riepilogo> elencaRichieste(Utente utente) throws SQLException {
        return repository.trovaPerDipendente(verificaDipendente(utente));
    }

    /**
     * Nell'applicazione usiamo la data corrente italiana.
     */
    public RichiestaMalattiaService() {
        this(Clock.system(ZoneId.of("Europe/Rome")));
    }

    /**
     * Nei test possiamo fornire un orologio con una data fissa.
     * Questo rende i risultati indipendenti dal giorno di esecuzione.
     */
    public RichiestaMalattiaService(Clock orologio) {
        this(orologio, new RichiestaMalattiaRepository());
    }

    /** Nei test il repository simulato evita qualsiasi connessione a MySQL. */
    public RichiestaMalattiaService(Clock orologio, RichiestaMalattiaRepository repository) {
        this.orologio = Objects.requireNonNull(
                orologio,
                "L'orologio è obbligatorio."
        );
        this.repository = Objects.requireNonNull(repository, "Il repository è obbligatorio.");
    }

    /**
     * Valida e salva la richiesta iniziale, restituendo il suo identificativo.
     * Il controller deve passare l'utente della sessione e mostrare il successo
     * solo dopo il ritorno di questo metodo. Gli errori SQL vengono propagati:
     * preparare una richiesta non equivale ad averla salvata.
     */
    public int inviaRichiesta(Utente utente, String titolo, CertificatoMalattia certificato)
            throws SQLException {
        RichiestaMalattia richiesta = preparaRichiesta(utente, titolo, certificato);
        // La data viene dall'orologio del service, non da un campo del modulo.
        return repository.salvaNuova(richiesta, LocalDateTime.now(orologio));
    }

    /** Il calendario e il controllo all'invio usano la stessa finestra di tre giorni. */
    public boolean inizioConsentito(LocalDate giorno) {
        var oggi = LocalDate.now(orologio);
        return !giorno.isBefore(oggi) && !giorno.isAfter(oggi.plusDays(2));
    }

    /**
     * Controlla il certificato iniziale, senza salvare nulla.
     *
     * La fine può essere futura: la malattia può essere ancora
     * in corso al momento dell'invio.
     */
    public void verificaCertificatoIniziale(
            CertificatoMalattia certificato
    ) {
        if (certificato == null) {
            throw new IllegalArgumentException(
                    "Allega un certificato alla richiesta."
            );
        }

        // Fuori dall'if: qui sappiamo che il certificato esiste.
        verificaAllegato(certificato);
        if (!inizioConsentito(certificato.dataInizio())) {
            throw new IllegalArgumentException(
                    "La data di inizio deve essere oggi, domani o dopodomani."
            );
        }
    }
    /**
     * Verifica che il nuovo certificato estenda senza interruzioni
     * il periodo già documentato dalla richiesta.
     *
     * Consente l'invio anticipato di un giorno: se il periodo
     * precedente termina oggi, la proroga può iniziare domani.
     * L'invio resta consentito fino al giorno di inizio della proroga compreso.
     * Dal giorno seguente occorre presentare una nuova richiesta.
     *
     * Non modifica lo storico e non salva sul database.
     */
    public void verificaProroga(
            RichiestaMalattia richiesta,
            CertificatoMalattia proroga
    ) {
        if (richiesta == null) {
            throw new IllegalArgumentException(
                    "Seleziona la richiesta da prolungare."
            );
        }

        if (proroga == null) {
            throw new IllegalArgumentException(
                    "Allega il certificato della proroga."
            );

        }
        // Dopo il controllo null, non dopo il throw dentro l'if.
        verificaAllegato(proroga);

        // Cerchiamo la fine più lontana nel tempo.
        // Non dipendiamo dall'ordine della lista dei certificati.
        LocalDate finePrecedente = richiesta.certificati().stream()
                .map(CertificatoMalattia::dataFine)
                .max(LocalDate::compareTo)
                .orElseThrow(() -> new IllegalArgumentException(
                        "La richiesta non contiene certificati."
                ));

        // La differenza deve essere esattamente un giorno:
        // niente sovrapposizioni e niente giorni scoperti.
        long distanza = java.time.temporal.ChronoUnit.DAYS.between(
                finePrecedente,
                proroga.dataInizio()
        );

        if (distanza != 1) {
            throw new IllegalArgumentException(
                    "La proroga deve iniziare il giorno successivo "
                            + "alla fine del periodo precedente."
            );
        }

        LocalDate oggi = LocalDate.now(orologio);
        // La continuita e gia verificata: l'inizio coincide con il giorno
        // successivo alla scadenza precedente, ultimo giorno utile per l'invio.
        if (oggi.isAfter(proroga.dataInizio())) {
            throw new IllegalArgumentException(
                    "Il termine per prolungare questa richiesta è scaduto. "
                            + "Crea una nuova richiesta con il nuovo certificato."
            );
        }
        LocalDate domani = oggi.plusDays(1);

        if (proroga.dataInizio().isAfter(domani)) {
            throw new IllegalArgumentException(
                    "Puoi inviare la proroga al massimo "
                            + "il giorno prima del suo inizio."
            );
        }
    }
    /**
     * Esegue i controlli preliminari sull'allegato.
     *
     * Estensione e firma non garantiscono che tutte le pagine
     * siano leggibili: non si tratta di una validazione completa del PDF.
     */
    private void verificaAllegato(CertificatoMalattia certificato) {
        // Il dipendente invia documenti nuovi; non puo attribuirsi una validazione
        // o una nota del caposala passando valori costruiti dal chiamante.
        if (certificato.stato() != it.disagili.turnogiusto.model.StatoCertificato.INVIATO
                || certificato.notaCaposala() != null || certificato.motivoRifiuto() != null) {
            throw new IllegalArgumentException("Un nuovo certificato deve essere INVIATO e senza nota del caposala.");
        }
        if (!certificato.nomeFile().toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            throw new IllegalArgumentException(
                    "Seleziona un documento con estensione .pdf."
            );
        }

        // Il model restituisce una copia: la leggiamo una sola volta.
        byte[] contenuto = certificato.contenutoPdf();

        if (contenuto.length > DIMENSIONE_MASSIMA_PDF) {
            throw new IllegalArgumentException(
                    "Il PDF non può superare 5 MiB."
            );
        }

        byte[] firma = "%PDF-".getBytes(StandardCharsets.US_ASCII);

        if (contenuto.length < firma.length) {
            throw new IllegalArgumentException(
                    "Il documento non contiene un'intestazione PDF riconoscibile."
            );
        }

        for (int i = 0; i < firma.length; i++) {
            if (contenuto[i] != firma[i]) {
                throw new IllegalArgumentException(
                        "Il documento non contiene un'intestazione PDF riconoscibile."
                );
            }
        }
    }
    /**
     * Verifica che l'utente sia un dipendente e restituisce
     * l'identificativo della sua anagrafica.
     *
     * Il controller passerà l'utente ottenuto dalla sessione:
     * l'identificativo non dovrà provenire da un campo del modulo.
     *
     * Questo controllo riguarda l'invio personale US17.
     * Le autorizzazioni per consultare e validare documenti
     * altrui saranno gestite separatamente con US15.
     */
    public int verificaDipendente(Utente utente) {
        if (utente == null) {
            throw new IllegalArgumentException(
                    "Accedi prima di inviare una richiesta."
            );
        }

        if (utente.tipo() != TipoUtente.DIPENDENTE) {
            throw new IllegalArgumentException(
                    "L'invio della richiesta è riservato ai dipendenti."
            );
        }

        return utente.dipendenteId();
    }
    /**
     * Verifica che la richiesta appartenga al dipendente collegato.
     *
     * Serve per la consultazione personale e per l'invio delle proroghe.
     * Non definisce i permessi di consultazione e validazione di US15.
     *
     * Quando collegheremo il database, la richiesta dovrà essere
     * riletta dal repository: il proprietario non deve essere
     * un valore scelto o modificabile nel modulo.
     */
    public void verificaProprietario(
            Utente utente,
            RichiestaMalattia richiesta
    ) {
        // Riutilizziamo il controllo già scritto:
        // niente accesso anonimo o invio personale del titolare.
        int dipendenteId = verificaDipendente(utente);

        if (richiesta == null) {
            throw new IllegalArgumentException(
                    "Seleziona una richiesta."
            );
        }

        if (richiesta.dipendenteId() != dipendenteId) {
            throw new IllegalArgumentException(
                    "Puoi consultare o prolungare soltanto le tue richieste."
            );
        }
    }
    /**
     * Prepara una nuova richiesta dopo aver verificato
     * l'utente e il certificato iniziale.
     *
     * L'ID del dipendente proviene dall'utente collegato,
     * non da un campo compilabile nella schermata.
     *
     * Non salva sul database: restituire la richiesta
     * non significa che l'invio sia stato completato.
     */
    public RichiestaMalattia preparaRichiesta(
            Utente utente,
            String titolo,
            CertificatoMalattia certificato
    ) {
        // Solo un dipendente può preparare una richiesta personale.
        int dipendenteId = verificaDipendente(utente);

        // Riutilizziamo i controlli sulle date e sull'allegato PDF.
        verificaCertificatoIniziale(certificato);

        // Il model controlla anche che il titolo non sia vuoto.
        // Una nuova richiesta contiene soltanto il certificato iniziale.
        return new RichiestaMalattia(
                dipendenteId,
                titolo,
                List.of(certificato)
        );
    }
    /**
     * Prepara la richiesta aggiornata senza salvare sul database.
     * Conserva tutti i certificati precedenti e lascia invariata
     * la richiesta originale.
     */
    public RichiestaMalattia preparaProroga(
            Utente utente,
            RichiestaMalattia richiesta,
            CertificatoMalattia proroga
    ) {
        // Solo il dipendente a cui appartiene può prolungarla.
        verificaProprietario(utente, richiesta);

        // Controlla PDF, continuità e termine massimo di invio.
        verificaProroga(richiesta, proroga);

        // Copiamo lo storico perché la lista originale è immutabile.
        var certificatiAggiornati = new ArrayList<>(
                richiesta.certificati()
        );
        certificatiAggiornati.add(proroga);

        return new RichiestaMalattia(
                richiesta.dipendenteId(),
                richiesta.titolo(),
                certificatiAggiornati
        );
    }

}
