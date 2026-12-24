package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.RichiestaScambio;
import it.disagili.turnogiusto.model.StatoScambio;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.Contratto;
import it.disagili.turnogiusto.model.RiferimentoTurno;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Dati;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import it.disagili.turnogiusto.model.AccessoServizioCaposala;
import it.disagili.turnogiusto.repository.GestioneCaposalaRepository;
import java.sql.Connection;

import java.time.LocalDateTime;
import java.time.Clock;
import java.util.Objects;

/**
 * Gestisce le decisioni sulle richieste
 * di scambio turno già accettate dal collega.
 *
 * US12 - Approvazione e rifiuto degli scambi.
 */
public class ApprovazioneScambioService {

    private final VerificaScambioService verificaScambioService;

    // Riutilizziamo US23 per verificare il codice
    // e l'incarico attuale del caposala.
    private final GestioneCaposalaRepository caposalaRepository = new GestioneCaposalaRepository();


    public ApprovazioneScambioService() {
        this(new VerificaScambioService());
    }

    /**
     * Permette di fornire il servizio di verifica
     * anche durante i test JUnit.
     */
    public ApprovazioneScambioService(
            VerificaScambioService verificaScambioService
    ) {
        this(verificaScambioService, new RichiestaScambioRepository());
    }

    /**
     * Prepara il rifiuto in memoria senza intervenire sul piano.
     * Il chiamante dovrà verificare chi può decidere prima di salvare l'esito.
     */
    RichiestaScambio preparaRifiuto(
            RichiestaScambio richiesta,
            int responsabileId,
            String motivazioneRifiuto,
            LocalDateTime dataDecisione
    ) {
        Objects.requireNonNull(richiesta, "La richiesta di scambio è obbligatoria.");

        // Una richiesta ancora in attesa del collega è attiva, ma il responsabile
        // può decidere soltanto dopo l'accettazione del collega.
        if (!richiesta.daValutareCaposala() && !richiesta.daValutareTitolare()) {
            throw new IllegalArgumentException("La richiesta non è in attesa di approvazione.");
        }

        // Conserviamo la motivazione originale separata dal motivo del rifiuto.
        // Il costruttore del record controlla autore, data e motivazione obbligatoria.
        return new RichiestaScambio(
                richiesta.id(),
                richiesta.richiedenteId(),
                richiesta.destinatarioId(),
                richiesta.turnoRichiedente(),
                richiesta.turnoDestinatario(),
                StatoScambio.RIFIUTATO,
                richiesta.dataRichiesta(),
                richiesta.motivazione(),
                responsabileId,
                dataDecisione,
                motivazioneRifiuto
        );
    }
    /**
     * Recupera le eventuali violazioni dei vincoli US07
     * prima dell'approvazione dello scambio.
     *
     * Gli avvisi saranno mostrati al responsabile
     * per consentirgli una decisione consapevole.
     */
    public List<String> verificaPrimaDiApprovare(
            RichiestaScambio richiesta,
            PianoSettimanale piano,
            List<AssegnazioneTurno> confinanti,
            List<Contratto> contratti
    ) {

        // Utilizziamo il servizio realizzato precedentemente
        // per simulare lo scambio e verificare i vincoli.
        return verificaScambioService.verificaScambio(
                piano,
                richiesta,
                confinanti,
                contratti
        );
    }
    /**
     * Prepara l'approvazione dello scambio.
     *
     * In presenza di violazioni US07 è necessaria
     * una conferma esplicita del responsabile.
     */
    RichiestaScambio preparaApprovazione(
            RichiestaScambio richiesta,
            int responsabileId,
            LocalDateTime dataDecisione,
            List<String> violazioni,
            boolean confermaViolazioni
    ) {

        Objects.requireNonNull(richiesta,
                "La richiesta di scambio è obbligatoria.");

        Objects.requireNonNull(violazioni,
                "L'elenco delle violazioni è obbligatorio.");

        // Impedisce di approvare richieste già concluse
        // oppure ancora in attesa del collega.
        if (!richiesta.daValutareCaposala()
                && !richiesta.daValutareTitolare()) {

            throw new IllegalArgumentException(
                    "La richiesta non è in attesa di approvazione."
            );
        }

        // Se esistono violazioni, il responsabile
        // deve averle confermate esplicitamente.
        if (!violazioni.isEmpty() && !confermaViolazioni) {

            throw new IllegalStateException(
                    "È necessario confermare le violazioni "
                            + "prima di approvare lo scambio."
            );
        }

        // Conserviamo i dati originali dello scambio
        // e registriamo la decisione del responsabile.
        return new RichiestaScambio(
                richiesta.id(),
                richiesta.richiedenteId(),
                richiesta.destinatarioId(),
                richiesta.turnoRichiedente(),
                richiesta.turnoDestinatario(),
                StatoScambio.APPROVATO,
                richiesta.dataRichiesta(),
                richiesta.motivazione(),
                responsabileId,
                dataDecisione,
                null
        );
    }
    /**
     * Verifica se un dipendente è stato confermato
     * come caposala nello specifico servizio
     * coinvolto nello scambio.
     *
     * Riutilizza gli incarichi gestiti dalla US22.
     */
    private boolean isCaposalaDelTurno(
            PianoSettimanale piano,
            RiferimentoTurno turno,
            int dipendenteId
    ) {

        return piano.caposala()
                .stream()
                .anyMatch(incarico ->

                        // Controlla il dipendente interessato.
                        incarico.dipendenteId() == dipendenteId

                                // Controlla il giorno del servizio.
                                && incarico.giorno().equals(
                                turno.inizio().toLocalDate()
                        )

                                // Distingue il pranzo dalla cena.
                                && incarico.servizio() == turno.servizio()

                                // Considera soltanto incarichi confermati.
                                && incarico.confermato()
                );
    }
    /**
     * Determina a quale responsabile deve essere
     * indirizzata la richiesta di scambio.
     *
     * Se almeno uno dei partecipanti è caposala
     * nel proprio turno, decide il titolare.
     *
     * Negli altri casi decide il caposala
     * del servizio del richiedente.
     */
    public StatoScambio determinaResponsabile(
            PianoSettimanale piano,
            RichiestaScambio richiesta
    ) {

        Objects.requireNonNull(piano,
                "Il piano settimanale è obbligatorio.");

        Objects.requireNonNull(richiesta,
                "La richiesta di scambio è obbligatoria.");

        // Verifichiamo che entrambi i dipendenti
        // siano ancora assegnati ai rispettivi turni.
        verificaScambioService.trovaTurnoAssegnato(
                piano,
                richiesta.turnoRichiedente(),
                richiesta.richiedenteId()
        );

        verificaScambioService.trovaTurnoAssegnato(
                piano,
                richiesta.turnoDestinatario(),
                richiesta.destinatarioId()
        );

        // Controlliamo l'incarico del richiedente.
        boolean richiedenteCaposala = isCaposalaDelTurno(
                piano,
                richiesta.turnoRichiedente(),
                richiesta.richiedenteId()
        );

        // Controlliamo l'incarico del destinatario.
        boolean destinatarioCaposala = isCaposalaDelTurno(
                piano,
                richiesta.turnoDestinatario(),
                richiesta.destinatarioId()
        );

        // Basta che uno dei due sia caposala
        // per richiedere l'intervento del titolare.
        if (richiedenteCaposala || destinatarioCaposala) {

            return StatoScambio.IN_ATTESA_TITOLARE;
        }

        // Scambio ordinario tra dipendenti.
        return StatoScambio.IN_ATTESA_CAPOSALA;
    }
    /**
     * Verifica che la richiesta appartenga al servizio
     * per il quale il caposala ha ottenuto l'accesso.
     *
     * L'accesso deve essere stato precedentemente
     * verificato attraverso la US23.
     */
    boolean appartieneAlServizio(
            RichiestaScambio richiesta,
            AccessoServizioCaposala accesso
    ) {

        Objects.requireNonNull(richiesta,
                "La richiesta di scambio è obbligatoria.");

        Objects.requireNonNull(accesso,
                "L'accesso del caposala è obbligatorio.");

        // Escludiamo le richieste già concluse
        // e quelle riservate al titolare.
        if (!richiesta.daValutareCaposala()) {
            return false;
        }

        // Il responsabile competente è il caposala
        // del turno originale del richiedente.
        RiferimentoTurno turno =
                richiesta.turnoRichiedente();

        // Controlliamo il giorno del servizio.
        boolean stessoGiorno =
                turno.inizio().toLocalDate()
                        .equals(accesso.giorno());

        // Distinguiamo il pranzo dalla cena.
        boolean stessoServizio =
                turno.servizio() == accesso.servizio();

        return stessoGiorno && stessoServizio;
    }

    /** Scarta gli accessi impossibili prima di aprire la connessione. */
    private static void verificaCredenzialiCaposala(Utente utente, String codice) {
        // Il titolare dispone di una gestione separata.
        if (utente == null || utente.isTitolare()) {

            throw new SecurityException(
                    "Accesso riservato al caposala."
            );
        }

        // Il codice deve essere presente.
        if (codice == null || codice.isBlank()) {

            throw new IllegalArgumentException(
                    "Inserisci il codice del servizio."
            );
        }

    }

    // US23 controlla l'identità, l'incarico confermato, la presenza e la scadenza.
    private AccessoServizioCaposala verificaAccessoCaposala(
            Connection connessione, Utente utente, String codice
    ) throws SQLException {
        Objects.requireNonNull(connessione, "La connessione è obbligatoria.");
        return caposalaRepository.trovaAccesso(
                connessione,
                codice.strip(),
                utente.dipendenteId()
        ).filter(a -> a.dipendenteId() == utente.dipendenteId()
                && a.codice().equals(codice.strip())).orElseThrow(() -> new SecurityException(
                "Codice non valido oppure incarico scaduto."
        ));
    }

    /** Il controller passa l'utente di sessione e il codice, mai il giorno scelto a mano. */
    public List<Voce> inAttesaCaposala(Utente utente, String codice) throws SQLException {
        verificaCredenzialiCaposala(utente, codice);
        return repository.transazione(c -> {
            var accesso = verificaAccessoCaposala(c, utente, codice);
            return repository.inAttesaCaposala(c, accesso, LocalDateTime.now(orologio)).stream()
                    .filter(v -> appartieneAlServizio(v.richiesta(), accesso))
                    .filter(v -> v.richiesta().richiedenteId() != accesso.dipendenteId()
                            && v.richiesta().destinatarioId() != accesso.dipendenteId())
                    .toList();
        });
    }

    /** Riaprire una voce richiede un nuovo controllo, anche se prima figurava in elenco. */
    public Voce dettaglioCaposala(Utente utente, String codice, int id) throws SQLException {
        return inAttesaCaposala(utente, codice).stream()
                .filter(v -> Objects.equals(v.richiesta().id(), id))
                .findFirst().orElseThrow(() -> new SecurityException("Richiesta non disponibile per questo servizio."));
    }

    /**
     * Rilegge accesso e richiesta sulla connessione della decisione.
     * Il controllo fatto all'apertura della schermata può essere ormai superato.
     */
    private Dati caricaScambioAutorizzato(Connection connessione, AccessoServizioCaposala accesso,
                                           int richiestaId) throws SQLException {
        var dati = repository.caricaCaposala(connessione, richiestaId);
        var richiesta = dati.richiesta();

        // Il codice vale solo per il servizio del richiedente. Il responsabile
        // non può decidere su una richiesta in cui compare come partecipante.
        if (!appartieneAlServizio(richiesta, accesso)
                || richiesta.richiedenteId() == accesso.dipendenteId()
                || richiesta.destinatarioId() == accesso.dipendenteId()) {
            throw new SecurityException("Non puoi valutare questo scambio.");
        }

        // US06B o US13 potrebbero aver cambiato le assegnazioni dopo l'invio.
        // Se uno dei partecipanti è diventato caposala, deve decidere il titolare.
        if (determinaResponsabile(dati.piano(), richiesta) != StatoScambio.IN_ATTESA_CAPOSALA) {
            throw new IllegalStateException("Lo scambio richiede la valutazione del titolare.");
        }
        return dati;
    }

    /**
     * La schermata usa i due turni della richiesta e gli avvisi. Conserviamo il piano
     * simulato internamente per accorgerci di modifiche avvenute prima del clic finale.
     */
    public static final class AnteprimaCaposala {
        private final int accountId;
        private final Anteprima verifica;

        private AnteprimaCaposala(int accountId, Anteprima verifica) {
            this.accountId = accountId;
            this.verifica = verifica;
        }

        public RichiestaScambio richiesta() { return verifica.richiesta(); }
        public List<String> avvisi() { return verifica.avvisi(); }
    }

    @FunctionalInterface
    private interface OperazioneScambio<T> {
        T esegui(Connection c, Dati dati) throws SQLException;
    }

    // Se il piano è cambiato salviamo solo la chiusura o il cambio di coda.
    // L'avviso va sollevato DOPO il commit, altrimenti il rollback lo annullerebbe.
    private <T> T conScambio(Utente utente, String codice, int id, OperazioneScambio<T> operazione)
            throws SQLException {
        record Risposta<V>(V valore, StatoScambio modifica) {}
        Risposta<T> risposta = repository.transazione(c -> {
            var accesso = codice == null ? null : verificaAccessoCaposala(c, utente, codice);
            var modifica = repository.aggiornaStato(c, LocalDateTime.now(orologio), id, accesso);
            if (modifica != null) return new Risposta<T>(null, modifica);
            var dati = accesso == null ? repository.carica(c, id) : caricaScambioAutorizzato(c, accesso, id);
            return new Risposta<>(operazione.esegui(c, dati), null);
        });
        if (risposta.modifica() != null) {
            throw new IllegalStateException(switch (risposta.modifica()) {
                case SCADUTO -> "Scambio scaduto. Uno dei turni è già iniziato.";
                case ANNULLATO -> "Scambio annullato. Le assegnazioni del piano sono cambiate.";
                default -> "È cambiato il responsabile dello scambio. Aggiorna l’elenco.";
            });
        }
        return risposta.valore();
    }

    /** Simula entrambe le sostituzioni senza applicarle al piano. */
    public AnteprimaCaposala apriCaposala(Utente utente, String codice, int richiestaId) throws SQLException {
        verificaCredenzialiCaposala(utente, codice);
        return conScambio(utente, codice, richiestaId,
                (c, dati) -> new AnteprimaCaposala(utente.id(), simulaConAvvisi(dati)));
    }

    /** Autorizzazione, verifica US07, scambio ed esito condividono la stessa connessione. */
    public void approvaCaposala(Utente utente, String codice, AnteprimaCaposala vista,
                               boolean confermaAvvisi) throws SQLException {
        verificaCredenzialiCaposala(utente, codice);
        Objects.requireNonNull(vista, "Apri lo scambio prima di approvarlo.");
        if (vista.accountId != utente.id()) {
            throw new SecurityException("Riapri lo scambio con il tuo account.");
        }
        conScambio(utente, codice, vista.richiesta().id(), (c, dati) -> {
            // Una conferma riguarda solo gli avvisi che il caposala ha potuto leggere.
            var attuale = simulaConAvvisi(dati);
            if (!attuale.equals(vista.verifica)) {
                throw new IllegalStateException("Piano, richiesta o avvisi cambiati. Riapri lo scambio.");
            }
            var esito = preparaApprovazione(dati.richiesta(), utente.id(),
                    oraPrimaDeiTurni(dati.richiesta()), attuale.avvisi(), confermaAvvisi);

            // Gli incarichi rimangono invariati. Se una scrittura fallisce,
            // repository.transazione annulla anche le altre operazioni.
            repository.aggiornaPiano(c, dati.piano(), attuale.simulato(), esito);
            repository.decidiCaposala(c, esito, attuale.avvisi());
            return null;
        });
    }

    /** Registra il rifiuto motivato senza modificare turni o incarichi. */
    public void rifiutaCaposala(Utente utente, String codice, RichiestaScambio vista,
                               String motivazione) throws SQLException {
        Objects.requireNonNull(vista, "La richiesta è obbligatoria.");
        if (vista.id() == null) throw new IllegalArgumentException("La richiesta non è ancora salvata.");

        verificaCredenzialiCaposala(utente, codice);
        conScambio(utente, codice, vista.id(), (connessione, dati) -> {
            if (!vista.equals(dati.richiesta())) {
                throw new IllegalStateException("Richiesta modificata. Riaprila.");
            }

            // Per lo storico serve l'ID dell'account che ha deciso. L'ID del
            // dipendente è servito a US23 per verificare l'incarico.
            var esito = preparaRifiuto(dati.richiesta(), utente.id(), motivazione, oraPrimaDeiTurni(vista));
            repository.decidiCaposala(connessione, esito, List.of());
            return null;
        });
    }

    // La scelta è legata a una riga precisa, anche quando si liberano due incarichi.
    public record Candidato(int id, String nome) {
        @Override public String toString() { return nome + " (ID " + id + ")"; }
    }

    public record Sostituzione(RiferimentoTurno turno, List<Candidato> candidati) {
        public Sostituzione { candidati = List.copyOf(candidati); }

        // Il titolare sceglie solo quando ci sono più alternative idonee.
        public boolean automatica() { return candidati.size() == 1; }
    }

    public record Anteprima(RichiestaScambio richiesta, PianoSettimanale simulato,
                            List<Sostituzione> sostituzioni, List<String> avvisi) {
        public Anteprima {
            sostituzioni = List.copyOf(sostituzioni);
            avvisi = List.copyOf(avvisi);
        }

        public boolean senzaSostituti() {
            return sostituzioni.stream().anyMatch(s -> s.candidati().isEmpty());
        }
    }

    private final CaposalaService incarichi = new CaposalaService();
    private final RichiestaScambioRepository repository;
    private final Clock orologio;

    public ApprovazioneScambioService(VerificaScambioService verifica, RichiestaScambioRepository repository) {
        this(verifica, repository, Clock.system(java.time.ZoneId.of("Europe/Rome")));
    }

    public ApprovazioneScambioService(VerificaScambioService verifica, RichiestaScambioRepository repository, Clock orologio) {
        this.verificaScambioService = Objects.requireNonNull(verifica);
        this.repository = Objects.requireNonNull(repository);
        this.orologio = Objects.requireNonNull(orologio);
    }

    private static void richiediTitolare(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.VALUTA_SCAMBI_CAPOSALA)) {
            throw new SecurityException("Questa operazione è riservata al titolare.");
        }
    }

    public List<Voce> inAttesa(Utente utente) throws SQLException {
        richiediTitolare(utente);
        return repository.inAttesa(LocalDateTime.now(orologio));
    }

    public Anteprima apri(Utente utente, int id) throws SQLException {
        richiediTitolare(utente);
        return conScambio(utente, null, id, (c, dati) -> anteprima(dati));
    }

    // Controlliamo anche gli incarichi attuali: il piano può essere cambiato dopo US14.
    private void verificaCompetenza(Dati dati) {
        var r = dati.richiesta();
        if (!r.daValutareTitolare() || determinaResponsabile(dati.piano(), r) != StatoScambio.IN_ATTESA_TITOLARE) {
            throw new IllegalStateException("Lo scambio non compete più al titolare. Aggiorna l’elenco.");
        }
    }

    Anteprima anteprima(Dati dati) {
        verificaCompetenza(dati);
        return simulaConAvvisi(dati);
    }

    // Chiamato dopo il controllo di competenza specifico per titolare o caposala.
    private Anteprima simulaConAvvisi(Dati dati) {
        var r = dati.richiesta();
        var piano = dati.piano();
        var simulato = verificaScambioService.simulaScambio(piano, r);
        var scelte = new ArrayList<Sostituzione>();
        for (var turno : List.of(r.turnoRichiedente(), r.turnoDestinatario())) {
            boolean primo = turno.equals(r.turnoRichiedente());
            int uscente = primo ? r.richiedenteId() : r.destinatarioId();
            if (!isCaposalaDelTurno(piano, turno, uscente)) continue;

            // US22 considera chi lavorerà dopo lo scambio, incluso il collega entrante.
            var giorno = turno.inizio().toLocalDate();
            var idonei = incarichi.candidati(simulato, giorno, turno.servizio(),
                    dati.dipendentiIl(giorno), dati.assenze()).stream()
                    .map(d -> new Candidato(d.getId(), d.getNomeCompleto())).toList();
            scelte.add(new Sostituzione(turno, idonei));
        }
        var avvisi = verificaPrimaDiApprovare(r, piano, dati.confinanti(), dati.contratti());
        return new Anteprima(r, simulato, scelte, avvisi);
    }

    PianoSettimanale applicaScelte(Dati dati, Anteprima attuale, Map<RiferimentoTurno, Integer> scelte) {
        if (attuale.senzaSostituti()) {
            throw new IllegalStateException("Manca un cameriere full-time idoneo. Lo scambio non è approvabile.");
        }
        var risultato = attuale.simulato();
        if (scelte.keySet().stream().anyMatch(t -> attuale.sostituzioni().stream()
                .noneMatch(s -> s.turno().equals(t)))) {
            throw new IllegalArgumentException("La scelta riguarda un servizio estraneo allo scambio.");
        }
        for (var s : attuale.sostituzioni()) {
            var turno = s.turno();
            var giorno = turno.inizio().toLocalDate();
            // La lista è stata ricalcolata sul piano simulato nella transazione.
            // Anche se la schermata non invia una scelta, l'unico idoneo riceve l'incarico.
            Integer id = s.automatica() ? Integer.valueOf(s.candidati().getFirst().id()) : scelte.get(turno);
            if (s.automatica() && scelte.containsKey(turno) && !id.equals(scelte.get(turno))) {
                throw new IllegalArgumentException("Il sostituto indicato non è più idoneo.");
            }
            if (id == null || s.candidati().stream().noneMatch(d -> d.id() == id)) {
                throw new IllegalArgumentException("Seleziona un sostituto idoneo per il servizio.");
            }
            var scelto = dati.dipendentiIl(giorno).stream().filter(d -> d.getId() == id).findFirst().orElseThrow();
            risultato = incarichi.assegna(risultato, giorno, turno.servizio(), scelto, dati.assenze());
        }
        return risultato;
    }

    private LocalDateTime oraPrimaDeiTurni(RichiestaScambio richiesta) {
        var ora = LocalDateTime.now(orologio);
        if (richiesta.scadutaIl(ora)) {
            throw new IllegalStateException("Uno dei turni è già iniziato. Non è possibile scambiarlo.");
        }
        return ora;
    }

    public void approva(Utente utente, Anteprima vista, Map<RiferimentoTurno, Integer> scelte,
                        boolean confermaAvvisi) throws SQLException {
        richiediTitolare(utente);
        conScambio(utente, null, vista.richiesta().id(), (c, dati) -> {
            var attuale = anteprima(dati);
            if (!attuale.equals(vista)) {
                throw new IllegalStateException("Piano o avvisi cambiati. Riapri la richiesta e verifica le scelte.");
            }
            var finale = applicaScelte(dati, attuale, scelte);
            var ora = oraPrimaDeiTurni(dati.richiesta());
            var esito = preparaApprovazione(dati.richiesta(), utente.id(), ora,
                    attuale.avvisi(), confermaAvvisi);
            repository.aggiornaPiano(c, dati.piano(), finale, esito);
            repository.decidi(c, esito, attuale.avvisi());
            return null;
        });
    }

    public void rifiuta(Utente utente, RichiestaScambio vista, String motivo) throws SQLException {
        richiediTitolare(utente);
        conScambio(utente, null, vista.id(), (c, dati) -> {
            verificaCompetenza(dati);
            if (!vista.equals(dati.richiesta())) throw new IllegalStateException("Richiesta modificata. Riaprila.");
            var esito = preparaRifiuto(vista, utente.id(), motivo, oraPrimaDeiTurni(vista));
            repository.decidi(c, esito, List.of());
            return null;
        });
    }
}
