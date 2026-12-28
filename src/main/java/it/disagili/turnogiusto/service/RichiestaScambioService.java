package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Dati;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.repository.SostituzioneRepository;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * US14 - Il dipendente propone uno scambio e il collega risponde.
 * La proposta accettata passa al caposala (o al titolare), che decide con US12.
 * Qui il piano non viene mai modificato.
 */
public class RichiestaScambioService {

    /** Regola del cliente: la richiesta si fa fino a 3 ore prima dell'inizio del turno. */
    public static final Duration PREAVVISO = Duration.ofHours(3);

    /** Un turno di un dipendente, come si presenta nelle due scelte della schermata. */
    public record Posto(int dipendenteId, String nome, RiferimentoTurno turno) { }

    private final RichiestaScambioRepository repository;
    private final Clock orologio;
    private final VerificatorePropostaTurni verificatore = new VerificatoreVincoliUS07();
    private final SostituzioneRepository disponibilita = new SostituzioneRepository();

    public RichiestaScambioService() {
        this(new RichiestaScambioRepository(), Clock.system(ZoneId.of("Europe/Rome")));
    }

    public RichiestaScambioService(RichiestaScambioRepository repository, Clock orologio) {
        this.repository = Objects.requireNonNull(repository);
        this.orologio = Objects.requireNonNull(orologio);
    }

    /** I propri turni della settimana che si possono ancora offrire. */
    public List<Posto> mieiTurni(Utente utente, LocalDate giorno) throws SQLException {
        int io = richiediDipendente(utente);
        var lunedi = lunedi(giorno);
        return repository.transazione(c -> posti(repository.settimana(c, lunedi)).stream()
                .filter(p -> p.dipendenteId() == io && inTempo(p.turno(), ora()))
                .toList());
    }

    /** I turni dei colleghi con lo stesso ruolo che si possono chiedere in cambio di quello scelto. */
    public List<Posto> turniDeiColleghi(Utente utente, RiferimentoTurno mio) throws SQLException {
        int io = richiediDipendente(utente);
        Objects.requireNonNull(mio, "Scegli il turno da scambiare.");
        var lunedi = lunedi(mio.inizio().toLocalDate());
        return repository.transazione(c -> {
            var tutti = posti(repository.settimana(c, lunedi));
            return tutti.stream()
                    .filter(p -> p.dipendenteId() != io && p.turno().ruolo() == mio.ruolo()
                            && !p.turno().equals(mio) && inTempo(p.turno(), ora()))
                    // Nessuno dei due può trovarsi due volte nello stesso turno.
                    .filter(p -> tutti.stream().noneMatch(a -> a.dipendenteId() == p.dipendenteId() && a.turno().equals(mio)
                            || a.dipendenteId() == io && a.turno().equals(p.turno())))
                    .toList();
        });
    }

    /** Invia la proposta al collega, solo se lo scambio rispetta regole e contratti. */
    public int invia(Utente utente, RiferimentoTurno mio, Posto collega, String motivazione) throws SQLException {
        int io = richiediDipendente(utente);
        Objects.requireNonNull(mio, "Scegli il turno da scambiare.");
        Objects.requireNonNull(collega, "Scegli il turno del collega.");
        var suo = collega.turno();
        if (mio.ruolo() != suo.ruolo()) {
            throw new IllegalArgumentException("Si possono scambiare solo turni con lo stesso ruolo.");
        }
        return repository.transazione(c -> {
            var ora = ora();
            richiediPreavviso(mio, suo, ora);
            var proposta = new RichiestaScambio(null, io, collega.dipendenteId(), mio, suo,
                    StatoScambio.IN_ATTESA_COLLEGA, ora, motivazione, null, null, null);
            // Blocca i due posti e controlla assenze, certificati e altri scambi.
            int id = repository.inserisciSeLibera(c, proposta);
            // Se le regole non sono rispettate l'eccezione annulla anche l'inserimento.
            verificaRegole(c, proposta, repository.dati(c, proposta));
            return id;
        });
    }

    /** Richieste inviate e ricevute, dalla più recente. */
    public List<Voce> elenco(Utente utente) throws SQLException {
        int io = richiediDipendente(utente);
        return repository.transazione(c -> repository.delDipendente(c, io, ora()));
    }

    /** Il collega accetta: la richiesta passa al caposala, o al titolare se esce un caposala. */
    public StatoScambio accetta(Utente utente, RichiestaScambio vista) throws SQLException {
        return rispondi(utente, vista, true);
    }

    public void rifiuta(Utente utente, RichiestaScambio vista) throws SQLException {
        rispondi(utente, vista, false);
    }

    private StatoScambio rispondi(Utente utente, RichiestaScambio vista, boolean accettata) throws SQLException {
        int io = richiediDipendente(utente);
        Objects.requireNonNull(vista, "Seleziona una richiesta.");
        if (vista.destinatarioId() != io) {
            throw new SecurityException("Può rispondere solo il collega che ha ricevuto la richiesta.");
        }
        record Risposta(StatoScambio stato, boolean superata) { }
        Risposta risposta = repository.transazione(c -> {
            var ora = ora();
            var superata = repository.aggiornaStatoCollega(c, ora, vista.id());
            // La chiusura va salvata: l'avviso si solleva dopo il commit.
            if (superata != null) return new Risposta(superata, true);
            var dati = repository.caricaCollega(c, vista.id());
            var richiesta = dati.richiesta();
            if (richiesta.destinatarioId() != io) {
                throw new SecurityException("Può rispondere solo il collega che ha ricevuto la richiesta.");
            }
            var nuovo = StatoScambio.RIFIUTATO_COLLEGA;
            if (accettata) {
                richiediPreavviso(richiesta.turnoRichiedente(), richiesta.turnoDestinatario(), ora);
                repository.verificaIndisponibilita(c, richiesta, ora);
                verificaRegole(c, richiesta, dati);
                nuovo = new ApprovazioneScambioService().determinaResponsabile(dati.piano(), richiesta);
            }
            repository.rispondiCollega(c, richiesta.id(), nuovo, ora);
            return new Risposta(nuovo, false);
        });
        if (risposta.superata()) {
            throw new IllegalStateException(risposta.stato() == StatoScambio.SCADUTO
                    ? "Scambio scaduto. Uno dei turni è già iniziato."
                    : "Scambio annullato. Le assegnazioni del piano sono cambiate.");
        }
        return risposta.stato();
    }

    /**
     * Simula lo scambio. Blocca solo ciò che lo scambio peggiora: un avviso già presente
     * nel piano non deve impedire ogni richiesta della settimana.
     */
    private void verificaRegole(Connection c, RichiestaScambio r, Dati dati) throws SQLException {
        var daValutare = new RichiestaScambio(r.id(), r.richiedenteId(), r.destinatarioId(), r.turnoRichiedente(),
                r.turnoDestinatario(), StatoScambio.IN_ATTESA_CAPOSALA, r.dataRichiesta(), r.motivazione(),
                null, null, null);
        var simulato = new VerificaScambioService(verificatore).simulaScambio(dati.piano(), daValutare);
        var problemi = new ArrayList<>(verificatore.verificaPiano(simulato, dati.confinanti(), dati.contratti()));
        verificatore.verificaPiano(dati.piano(), dati.confinanti(), dati.contratti()).forEach(problemi::remove);

        // US03: chi è part-time riceve solo turni compresi nelle fasce che ha dato.
        var fasce = disponibilita.fasce(c, r.turnoRichiedente().ruolo());
        controllaFasce(dati, r.destinatarioId(), r.turnoRichiedente(), fasce, problemi);
        controllaFasce(dati, r.richiedenteId(), r.turnoDestinatario(), fasce, problemi);

        if (!problemi.isEmpty()) {
            throw new IllegalStateException("Lo scambio non rispetta le regole:\n" + String.join("\n", problemi));
        }
    }

    private static void controllaFasce(Dati dati, int dipendenteId, RiferimentoTurno turno,
                                       List<Disponibilita> fasce, List<String> problemi) {
        var persona = dati.dipendentiIl(turno.inizio().toLocalDate()).stream()
                .filter(d -> d.getId() == dipendenteId).findFirst().orElse(null);
        if (persona == null || !persona.isPartTime()) return;
        if (!GenerazioneTurniService.copreFasce(new AssegnazioneTurno(dipendenteId, turno.inizio(), turno.fine()),
                fasce.stream().filter(f -> f.getDipendenteId() == dipendenteId).toList())) {
            problemi.add(persona.getNomeCompleto() + " non ha dato disponibilità per il turno che riceverebbe.");
        }
    }

    private static List<Posto> posti(Dati dati) {
        var posti = new ArrayList<Posto>();
        for (Turno turno : dati.piano().turni()) {
            for (AssegnazioneTurno a : turno.assegnazioni()) {
                var nome = dati.persone().stream().filter(d -> d.getId() == a.dipendenteId())
                        .map(Dipendente::getNomeCompleto).findFirst().orElse("Dipendente " + a.dipendenteId());
                posti.add(new Posto(a.dipendenteId(), nome, RiferimentoTurno.daTurno(turno)));
            }
        }
        posti.sort(Comparator.comparing((Posto p) -> p.turno().inizio()).thenComparing(Posto::nome));
        return posti;
    }

    private static boolean inTempo(RiferimentoTurno turno, LocalDateTime ora) {
        return !ora.plus(PREAVVISO).isAfter(turno.inizio());
    }

    private static void richiediPreavviso(RiferimentoTurno primo, RiferimentoTurno secondo, LocalDateTime ora) {
        if (!inTempo(primo, ora) || !inTempo(secondo, ora)) {
            throw new IllegalStateException("Mancano meno di 3 ore all'inizio del turno: lo scambio non si può più fare.");
        }
    }

    private static LocalDate lunedi(LocalDate giorno) {
        return Objects.requireNonNull(giorno, "Scegli la settimana.")
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    private LocalDateTime ora() {
        return LocalDateTime.now(orologio);
    }

    private static int richiediDipendente(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.SCAMBI_TURNO)) {
            throw new SecurityException("Gli scambi di turno sono riservati ai dipendenti.");
        }
        return utente.dipendenteId();
    }
}
