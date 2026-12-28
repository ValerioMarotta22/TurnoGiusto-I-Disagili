package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.model.ConsuntivoDipendente.Ferie;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;

/**
 * Ferie e permessi secondo il CCNL Pubblici Esercizi, in ore.
 * - Ferie: 26 giorni l'anno su settimana di 6 giorni; un giorno vale un sesto delle ore settimanali.
 * - Permessi: 104 ore l'anno a tempo pieno (40 ore).
 * - Si matura un dodicesimo per ogni mese con almeno 15 giorni di contratto; il part-time in proporzione.
 * - Ciò che non si usa resta: nessuna scadenza.
 * - Si pagano fino al maturato, al costo orario del contratto di quel giorno.
 */
final class MaturazioneFerie {

    static final int GIORNI_FERIE_ANNUI = 26;
    static final int ORE_PERMESSO_ANNUE = 104;

    private MaturazioneFerie() { }

    /** Un giorno di ferie, o un permesso a ore, da scalare dal maturato. */
    private record Uso(LocalDate giorno, TipoAssenza tipo, long minuti) { }

    static Ferie calcola(List<Contratto> contratti, List<Assenza> assenze,
                         LocalDate dal, LocalDate al, LocalDate oggi) {
        long usatoFerie = 0;
        long usatoPermessi = 0;
        long ferie = 0;
        long permessi = 0;
        long scoperti = 0;
        BigDecimal paga = BigDecimal.ZERO;
        for (Uso uso : usi(contratti, assenze)) {
            // Il futuro non si paga e non scala ancora il saldo.
            if (uso.giorno().isAfter(al) || uso.giorno().isAfter(oggi)) continue;
            boolean diFerie = uso.tipo() == TipoAssenza.FERIE;
            var mese = YearMonth.from(uso.giorno());
            long disponibile = diFerie ? maturatoFerie(contratti, mese) - usatoFerie
                    : maturatoPermessi(contratti, mese) - usatoPermessi;
            long pagati = Math.max(0, Math.min(uso.minuti(), disponibile));
            if (diFerie) usatoFerie += pagati;
            else usatoPermessi += pagati;
            if (uso.giorno().isBefore(dal)) continue;
            if (diFerie) ferie += pagati;
            else permessi += pagati;
            scoperti += uso.minuti() - pagati;
            var costo = contratto(contratti, uso.giorno()).getCostoOrario();
            paga = paga.add(costo.multiply(BigDecimal.valueOf(pagati)));
        }
        var fineSaldo = YearMonth.from(al.isAfter(oggi) ? oggi : al);
        return new Ferie(ferie, permessi, scoperti,
                paga.divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP),
                maturatoFerie(contratti, fineSaldo) - usatoFerie,
                maturatoPermessi(contratti, fineSaldo) - usatoPermessi);
    }

    /** Minuti di ferie maturati dall'assunzione fino al mese indicato compreso. */
    static long maturatoFerie(List<Contratto> contratti, YearMonth fino) {
        // ore settimanali / 6 * 26 giorni / 12 mesi, in minuti: si divide una volta sola.
        return oreMensili(contratti, fino) * GIORNI_FERIE_ANNUI * 60 / (6 * 12);
    }

    static long maturatoPermessi(List<Contratto> contratti, YearMonth fino) {
        return oreMensili(contratti, fino) * ORE_PERMESSO_ANNUE * 60 / (Contratto.MAX_ORE_SETTIMANALI * 12);
    }

    /** Somma, mese per mese, delle ore settimanali del contratto. */
    private static long oreMensili(List<Contratto> contratti, YearMonth fino) {
        var inizio = contratti.stream().map(Contratto::getDataInizio).min(Comparator.naturalOrder());
        if (inizio.isEmpty()) return 0;
        long somma = 0;
        for (var mese = YearMonth.from(inizio.get()); !mese.isAfter(fino); mese = mese.plusMonths(1)) {
            int giorni = 0;
            int ore = 0;
            for (int g = 1; g <= mese.lengthOfMonth(); g++) {
                var contratto = contratto(contratti, mese.atDay(g));
                if (contratto != null) {
                    giorni++;
                    ore = contratto.getOreSettimanali();
                }
            }
            if (giorni >= 15) somma += ore;
        }
        return somma;
    }

    private static List<Uso> usi(List<Contratto> contratti, List<Assenza> assenze) {
        var usi = new ArrayList<Uso>();
        var giorniNellaSettimana = new HashMap<LocalDate, Integer>();
        for (Assenza a : assenze.stream().sorted(Comparator.comparing(Assenza::inizio)).toList()) {
            if (a.tipo() == TipoAssenza.MALATTIA) continue;
            var durata = Duration.between(a.inizio(), a.fine());
            // Un permesso più breve di un giorno vale le sue ore effettive.
            if (a.tipo() == TipoAssenza.PERMESSO && durata.toHours() < 24) {
                var giorno = a.inizio().toLocalDate();
                if (contratto(contratti, giorno) != null) usi.add(new Uso(giorno, a.tipo(), durata.toMinutes()));
                continue;
            }
            for (var g = a.inizio().toLocalDate(); g.atStartOfDay().isBefore(a.fine()); g = g.plusDays(1)) {
                var contratto = contratto(contratti, g);
                var lunedi = g.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                // Una settimana intera di assenza vale 6 giorni, cioè le ore del contratto.
                if (contratto == null || giorniNellaSettimana.merge(lunedi, 1, Integer::sum) > 6) continue;
                usi.add(new Uso(g, a.tipo(), contratto.getOreSettimanali() * 10L));
            }
        }
        usi.sort(Comparator.comparing(Uso::giorno));
        return usi;
    }

    private static Contratto contratto(List<Contratto> contratti, LocalDate giorno) {
        return contratti.stream().filter(c -> c.isValidoIl(giorno)).findFirst().orElse(null);
    }
}
