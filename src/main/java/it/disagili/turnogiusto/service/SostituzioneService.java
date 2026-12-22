package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.Database;
import it.disagili.turnogiusto.repository.FornitoreConnessioni;
import it.disagili.turnogiusto.repository.SostituzioneRepository;
import it.disagili.turnogiusto.repository.SostituzioneRepository.Persona;
import it.disagili.turnogiusto.service.vincoli.AssegnazioneDaVerificare;
import it.disagili.turnogiusto.service.vincoli.TipoViolazione;
import it.disagili.turnogiusto.service.vincoli.VerificaVincoliService;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** US13A/B. La ricerca non scrive sul piano. Solo il titolare può confermare la proposta riletta. */
public class SostituzioneService {
    private final FornitoreConnessioni connessioni;
    private final SostituzioneRepository repository;
    private final Clock orologio;
    private final VerificaVincoliService vincoli = new VerificaVincoliService();

    public SostituzioneService() {
        this(Database::getConnection, new SostituzioneRepository(), Clock.systemDefaultZone());
    }

    SostituzioneService(FornitoreConnessioni connessioni, SostituzioneRepository repository, Clock orologio) {
        this.connessioni = connessioni;
        this.repository = repository;
        this.orologio = orologio;
    }

    private void richiediTitolare(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.SOSTITUZIONI)) {
            throw new SecurityException("Solo il titolare può gestire le sostituzioni.");
        }
    }

    /** Le assenze già registrate compaiono per prime. Restano selezionabili anche gli imprevisti. */
    public List<PostoAssegnato> elenco(Utente utente, LocalDate lunedi) throws SQLException {
        richiediTitolare(utente);
        PianoSettimanale.verificaInizioSettimana(lunedi);
        try (Connection c = connessioni.apri()) {
            var posti = repository.posti(c, lunedi, lunedi.plusWeeks(1));
            LocalDateTime ora = LocalDateTime.now(orologio);
            return posti.stream().filter(p -> p.inizio().isAfter(ora))
                    .sorted(Comparator.comparing(PostoAssegnato::assente).reversed()).toList();
        }
    }

    public Optional<PropostaSostituzione> cerca(Utente utente, PostoAssegnato posto) throws SQLException {
        richiediTitolare(utente);
        try (Connection c = connessioni.apri()) {
            return cerca(c, posto);
        }
    }

    private Optional<PropostaSostituzione> cerca(Connection c, PostoAssegnato posto) throws SQLException {
        LocalDate lunedi = posto.lunedi();
        // La domenica precedente e il lunedì successivo servono per le 11 ore di riposo.
        var posti = repository.posti(c, lunedi.minusDays(1), lunedi.plusDays(8));
        if (!posti.contains(posto) || !posto.inizio().isAfter(LocalDateTime.now(orologio))) {
            throw new IllegalStateException("Turno già iniziato o dati cambiati. Ricarica la settimana.");
        }
        return scegli(posto, posti, repository.personale(c, posto), repository.fasce(c, posto.ruolo()));
    }

    /** Prima l'ordinario, poi il minor extra. A parità prevalgono meno minuti pianificati e infine l'ID. */
    Optional<PropostaSostituzione> scegli(PostoAssegnato posto, List<PostoAssegnato> posti,
                                         List<Persona> personale, List<Disponibilita> fasce) {
        List<Contratto> contratti = personale.stream().map(p -> p.dipendente().getContratto()).toList();
        var colleghi = posti.stream().filter(p -> p.turnoId() == posto.turnoId()
                        && p.assegnazioneId() != posto.assegnazioneId())
                .map(p -> new AssegnazioneTurno(p.dipendenteId(), p.inizio(), p.fine())).toList();
        List<PropostaSostituzione> proposte = new ArrayList<>();
        for (Persona persona : personale) {
            Dipendente d = persona.dipendente();
            int id = d.getId();
            if (id == posto.dipendenteId() || d.getRuolo() != posto.ruolo() || persona.assente()
                    || !d.getContratto().isValidoIl(posto.inizio().toLocalDate())) continue;

            AssegnazioneTurno nuova = new AssegnazioneTurno(id, posto.inizio(), posto.fine());
            if (d.isPartTime() && !GenerazioneTurniService.copreFasce(nuova,
                    fasce.stream().filter(f -> f.getDipendenteId() == id).toList())) continue;

            valuta(posto, d, nuova, colleghi, posti, contratti).ifPresent(proposte::add);
        }
        return proposte.stream().min(Comparator.comparingLong(PropostaSostituzione::minutiStraordinario)
                .thenComparingLong(PropostaSostituzione::minutiPrima)
                .thenComparingInt(PropostaSostituzione::sostitutoId));
    }

    /** Solo il carico dell'entrante e la riga modificata dipendono da questa scelta. */
    private Optional<PropostaSostituzione> valuta(PostoAssegnato posto, Dipendente d, AssegnazioneTurno nuova,
                                                  List<AssegnazioneTurno> colleghi, List<PostoAssegnato> posti,
                                                  List<Contratto> contratti) {
        int id = d.getId();
        List<AssegnazioneDaVerificare> settimana = new ArrayList<>();
        List<AssegnazioneDaVerificare> confinanti = new ArrayList<>();
        for (PostoAssegnato p : posti) {
            if (p.dipendenteId() != id) continue;
            if (nuova.siSovrappone(new AssegnazioneTurno(id, p.inizio(), p.fine()))) return Optional.empty();
            var destinazione = p.lunedi().equals(posto.lunedi()) ? settimana : confinanti;
            destinazione.add(daVerificare(p, id));
        }
        var riga = new ArrayList<>(colleghi);
        riga.add(nuova);
        Turno turno = new Turno(posto.servizio(), posto.ruolo(), posto.inizio(), posto.fine(),
                posto.postiRichiesti(), riga);
        long prima = vincoli.calcolaMinutiSettimanali(id, posto.lunedi(), settimana);
        settimana.add(daVerificare(posto, id));
        try {
            if (!vincoli.verificaQuotaPartTime(turno, contratti).isEmpty()) return Optional.empty();
            var violazioni = vincoli.verificaSettimana(posto.lunedi(), settimana, confinanti, contratti);
            // US13B non disattiva US07. L'unica eccezione autorizzabile è il monte ore.
            if (violazioni.stream().anyMatch(v -> v.tipo() != TipoViolazione.MONTE_ORE_SUPERATO)) {
                return Optional.empty();
            }
        } catch (IllegalArgumentException contrattoIncompatibile) {
            // US07 rifiuta, ad esempio, due contratti nella settimana o un'assunzione a metà settimana.
            return Optional.empty();
        }
        return Optional.of(new PropostaSostituzione(posto, id, d.getNomeCompleto(), prima,
                d.getContratto().getOreSettimanali() * 60L));
    }

    private static AssegnazioneDaVerificare daVerificare(PostoAssegnato p, int id) {
        return new AssegnazioneDaVerificare(id, p.inizio().toLocalDate(), p.servizio(), p.inizio(), p.fine());
    }

    /** Ricalcola nel database prima di scrivere. Una conferma non vale per una persona o un extra diverso. */
    public void conferma(Utente utente, PropostaSostituzione proposta, boolean autorizzaStraordinario)
            throws SQLException {
        richiediTitolare(utente);
        if (proposta.minutiStraordinario() > 0 && !autorizzaStraordinario) {
            throw new IllegalStateException("Autorizza esplicitamente lo straordinario prima di assegnare.");
        }
        try (Connection c = connessioni.apri()) {
            // Le letture in SERIALIZABLE proteggono anche assenze, contratti e fasce fino al commit.
            c.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            c.setAutoCommit(false);
            try {
                repository.bloccaPiano(c, proposta.posto().lunedi());
                if (cerca(c, proposta.posto()).filter(proposta::equals).isEmpty()) {
                    throw new IllegalStateException("La proposta è cambiata. Ricalcola la sostituzione.");
                }
                repository.sostituisci(c, proposta);
                repository.registra(c, proposta, utente.id());
                c.commit();
            } catch (SQLException | RuntimeException errore) {
                try { c.rollback(); }
                catch (SQLException rollback) { errore.addSuppressed(rollback); }
                throw errore;
            }
        }
    }
}
