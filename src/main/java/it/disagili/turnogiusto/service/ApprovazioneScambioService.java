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
        this(verifica, repository, Clock.systemDefaultZone());
    }

    ApprovazioneScambioService(VerificaScambioService verifica, RichiestaScambioRepository repository, Clock orologio) {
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
        return repository.inAttesa();
    }

    public Anteprima apri(Utente utente, int id) throws SQLException {
        richiediTitolare(utente);
        return repository.transazione(c -> anteprima(repository.carica(c, id)));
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

    public void approva(Utente utente, Anteprima vista, Map<RiferimentoTurno, Integer> scelte,
                        boolean confermaAvvisi) throws SQLException {
        richiediTitolare(utente);
        repository.transazione(c -> {
            // Non teniamo blocchi aperti mentre il titolare legge la finestra.
            // Rileggiamo e confrontiamo il piano, i candidati e gli avvisi al clic finale.
            var dati = repository.carica(c, vista.richiesta().id());
            var attuale = anteprima(dati);
            if (!attuale.equals(vista)) {
                throw new IllegalStateException("Piano o avvisi cambiati. Riapri la richiesta e verifica le scelte.");
            }
            var finale = applicaScelte(dati, attuale, scelte);
            var ora = LocalDateTime.now(orologio);
            if (!ora.isBefore(dati.richiesta().turnoRichiedente().inizio())
                    || !ora.isBefore(dati.richiesta().turnoDestinatario().inizio())) {
                throw new IllegalStateException("Uno dei turni è già iniziato. Non è possibile scambiarlo.");
            }
            var esito = preparaApprovazione(dati.richiesta(), utente.id(), ora,
                    attuale.avvisi(), confermaAvvisi);
            repository.aggiornaPiano(c, dati.piano(), finale, esito);
            repository.decidi(c, esito, attuale.avvisi());
            return null;
        });
    }

    public void rifiuta(Utente utente, RichiestaScambio vista, String motivo) throws SQLException {
        richiediTitolare(utente);
        repository.transazione(c -> {
            var dati = repository.carica(c, vista.id());
            verificaCompetenza(dati);
            if (!vista.equals(dati.richiesta())) throw new IllegalStateException("Richiesta modificata. Riaprila.");
            var esito = preparaRifiuto(vista, utente.id(), motivo, LocalDateTime.now(orologio));
            repository.decidi(c, esito, List.of());
            return null;
        });
    }
}
