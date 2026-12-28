package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.ConsuntivoRepository;
import it.disagili.turnogiusto.repository.ConsuntivoRepository.TurnoAssegnato;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.SQLException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * US21 - conta le ore lavorate; US18 e US19 usano gli stessi numeri.
 *
 * Regole:
 * - conta un turno del piano salvato quando è terminato, tolti i minuti di ferie, permesso o malattia;
 * - scambi (US12) e sostituzioni (US13) cambiano l'assegnazione, quindi le ore vanno
 *   a chi ha lavorato davvero;
 * - è straordinario ciò che nella settimana (lunedì-domenica) supera le ore del contratto;
 * - ogni turno è pagato al costo orario del contratto valido quel giorno;
 * - lo straordinario è maggiorato del 30%, del 60% per le ore tra le 24 e le 6;
 * - ferie e permessi approvati sono pagati fino al maturato (vedi MaturazioneFerie).
 */
public class ConsuntivoService {

    /** CCNL Pubblici Esercizi: la maggiorazione notturna assorbe quella diurna, non si sommano. */
    static final BigDecimal MAGGIORAZIONE_DIURNA = new BigDecimal("0.30");
    static final BigDecimal MAGGIORAZIONE_NOTTURNA = new BigDecimal("0.60");

    private final ConsuntivoRepository repository;
    private final Clock orologio;

    public ConsuntivoService() {
        this(new ConsuntivoRepository(), Clock.system(ZoneId.of("Europe/Rome")));
    }

    public ConsuntivoService(ConsuntivoRepository repository, Clock orologio) {
        this.repository = Objects.requireNonNull(repository);
        this.orologio = Objects.requireNonNull(orologio);
    }

    /** US21: il periodo comprende entrambi gli estremi. */
    public List<ConsuntivoDipendente> oreLavorate(Utente utente, LocalDate dal, LocalDate al) throws SQLException {
        richiedi(utente, Funzione.ORE_LAVORATE);
        return calcola(dal, al);
    }

    /** US18 e US19: ore e retribuzioni di un mese. */
    public List<ConsuntivoDipendente> riepilogoMensile(Utente utente, YearMonth mese) throws SQLException {
        richiedi(utente, Funzione.RIEPILOGO_RETRIBUZIONI);
        Objects.requireNonNull(mese, "Scegli il mese.");
        return calcola(mese.atDay(1), mese.atEndOfMonth());
    }

    /** Il mese è concluso quando è finita anche l'ultima cena, che supera la mezzanotte. */
    public boolean concluso(YearMonth mese) {
        return LocalDateTime.now(orologio).isAfter(mese.plusMonths(1).atDay(1).atTime(6, 0));
    }

    private List<ConsuntivoDipendente> calcola(LocalDate dal, LocalDate al) throws SQLException {
        if (dal == null || al == null || al.isBefore(dal)) {
            throw new IllegalArgumentException("Scegli un periodo valido: la fine non può precedere l'inizio.");
        }
        // Dal lunedì: per lo straordinario contano anche le ore della settimana prima del periodo.
        var dati = repository.leggi(dal.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)), al.plusDays(1));
        var ora = LocalDateTime.now(orologio);
        var righe = new ArrayList<ConsuntivoDipendente>();
        for (Dipendente d : dati.dipendenti()) {
            var contratti = dati.contratti().stream().filter(c -> c.getDipendenteId() == d.getId()).toList();
            var turni = dati.turni().stream()
                    .filter(t -> t.dipendenteId() == d.getId() && lavorati(t) > 0 && !t.fine().isAfter(ora))
                    .sorted(Comparator.comparing(TurnoAssegnato::inizio)).toList();
            var ferie = MaturazioneFerie.calcola(contratti,
                    dati.ferieEPermessi().stream().filter(a -> a.dipendenteId() == d.getId()).toList(),
                    dal, al, ora.toLocalDate());
            var riga = riga(d, contratti, turni, dal, ferie);
            boolean inForza = contratti.stream().anyMatch(c -> !c.getDataInizio().isAfter(al)
                    && (c.getDataFine() == null || !c.getDataFine().isBefore(dal)));
            // Chi era in forza compare anche con zero ore.
            if (riga.turni() > 0 || inForza || ferie.paga().signum() > 0) righe.add(riga);
        }
        return righe;
    }

    private static ConsuntivoDipendente riga(Dipendente d, List<Contratto> contratti,
                                             List<TurnoAssegnato> turni, LocalDate dal,
                                             ConsuntivoDipendente.Ferie ferie) {
        int conteggio = 0;
        int senzaContratto = 0;
        long minuti = 0;
        long extra = 0;
        long nellaSettimana = 0;
        LocalDate settimana = null;
        // Importi in "euro per minuto": la divisione per 60 si fa una volta sola, alla fine.
        BigDecimal paga = BigDecimal.ZERO;
        BigDecimal pagaExtra = BigDecimal.ZERO;
        for (TurnoAssegnato t : turni) {
            LocalDate giorno = t.inizio().toLocalDate();
            LocalDate lunedi = giorno.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            if (!lunedi.equals(settimana)) {
                settimana = lunedi;
                nellaSettimana = 0;
            }
            long durata = lavorati(t);
            var contratto = contratti.stream().filter(c -> c.isValidoIl(giorno)).findFirst().orElse(null);
            long oltre = 0;
            if (contratto != null) {
                long limite = contratto.getOreSettimanali() * 60L;
                oltre = Math.max(0, nellaSettimana + durata - limite) - Math.max(0, nellaSettimana - limite);
            }
            nellaSettimana += durata;
            if (giorno.isBefore(dal)) continue;
            conteggio++;
            minuti += durata;
            extra += oltre;
            if (contratto == null) {
                senzaContratto++;
            } else {
                paga = paga.add(contratto.getCostoOrario().multiply(BigDecimal.valueOf(durata)));
                // Lo straordinario è la parte finale del turno: quella dopo mezzanotte vale di più.
                long notte = minutiNotturni(t.fine().minusMinutes(oltre), t.fine());
                var maggiorati = BigDecimal.valueOf(oltre)
                        .add(MAGGIORAZIONE_DIURNA.multiply(BigDecimal.valueOf(oltre - notte)))
                        .add(MAGGIORAZIONE_NOTTURNA.multiply(BigDecimal.valueOf(notte)));
                pagaExtra = pagaExtra.add(contratto.getCostoOrario().multiply(maggiorati));
                // La paga base dello straordinario è già in "paga": si aggiunge solo la differenza.
                paga = paga.add(contratto.getCostoOrario().multiply(maggiorati.subtract(BigDecimal.valueOf(oltre))));
            }
        }
        return new ConsuntivoDipendente(d.getId(), d.getNome(), d.getCognome(), d.getRuolo(), conteggio,
                minuti, extra, euro(paga).add(ferie.paga()), euro(pagaExtra), senzaContratto, ferie);
    }

    /** Minuti dell'intervallo compresi tra le 00:00 e le 06:00. */
    private static long minutiNotturni(LocalDateTime inizio, LocalDateTime fine) {
        long totale = 0;
        for (var giorno = inizio.toLocalDate(); !giorno.isAfter(fine.toLocalDate()); giorno = giorno.plusDays(1)) {
            var da = inizio.isAfter(giorno.atStartOfDay()) ? inizio : giorno.atStartOfDay();
            var a = fine.isBefore(giorno.atTime(6, 0)) ? fine : giorno.atTime(6, 0);
            totale += Math.max(0, Duration.between(da, a).toMinutes());
        }
        return totale;
    }

    /** Un permesso di due ore toglie due ore, non tutto il turno. */
    private static long lavorati(TurnoAssegnato t) {
        return Math.max(0, Duration.between(t.inizio(), t.fine()).toMinutes() - t.minutiAssenza());
    }

    private static BigDecimal euro(BigDecimal euroPerMinuto) {
        return euroPerMinuto.divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private static void richiedi(Utente utente, Funzione funzione) {
        if (!Autorizzazioni.consentita(utente, funzione)) {
            throw new SecurityException("Ore e retribuzioni sono riservate al titolare.");
        }
    }
}
