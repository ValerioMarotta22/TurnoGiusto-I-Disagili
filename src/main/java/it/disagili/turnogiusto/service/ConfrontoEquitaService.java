package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.model.Dipendente;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.model.Servizio;
import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.repository.DipendenteRepository;
import it.disagili.turnogiusto.repository.PianoRepository;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * US-20: confronta quanti turni serali e nel weekend ha ogni dipendente nei piani salvati di piu' settimane.
 *
 *   serale   = turno del servizio CENA;
 *   weekend  = turno che INIZIA di sabato o domenica (la cena del venerdi' che finisce dopo mezzanotte no);
 *   la cena del sabato conta quindi in tutte e due le colonne.
 *
 * Si confrontano solo i dipendenti A TEMPO PIENO: i part-time lavorano nelle fasce che indicano loro, quindi
 * compaiono in elenco con i loro turni ma non entrano nella media e non vengono segnalati.
 * La media si calcola tra i tempi pieni dello STESSO RUOLO. E' segnalato chi la supera di oltre il 50%
 * E di almeno 2 turni: la seconda condizione evita di segnalare differenze minime (2 turni contro 1).
 * Le settimane senza un piano salvato si saltano e vengono elencate nel risultato.
 *
 * Le ASSENZE (ferie, permessi, malattia) non influiscono: un servizio che cade durante un'assenza non conta
 * ne' tra i turni fatti ne' tra quelli in cui la persona poteva lavorare. La media del ruolo diventa quindi
 * "turni fatti per ogni servizio di presenza" e si rapporta ai servizi in cui ciascuno era presente.
 * Senza assenze coincide con la media semplice.
 */
public class ConfrontoEquitaService {

    public static final int SETTIMANE_PREDEFINITE = 4;
    public static final int SETTIMANE_MASSIME = 12;
    public static final int SOGLIA_PERCENTUALE = 50;
    public static final int SCARTO_MINIMO = 2;

    /**
     * Un conteggio di un dipendente, con la media del suo ruolo rapportata alla sua presenza
     * (0 per chi e' fuori dal confronto).
     */
    public record Conteggio(int turni, double mediaRuolo, boolean squilibrio) {
    }

    public record Riga(int dipendenteId, String nome, Ruolo ruolo, boolean partTime, boolean conAssenze,
                       Conteggio serali, Conteggio weekend, int totale) {
        public boolean haSquilibri() {
            return serali.squilibrio() || weekend.squilibrio();
        }
    }

    /**
     * primoGiorno e ultimoGiorno delimitano il periodo scelto; senzaPiano elenca i lunedi' delle settimane
     * saltate; righe e' vuota se nessuna settimana ha un piano.
     */
    public record Confronto(LocalDate primoGiorno, LocalDate ultimoGiorno, int settimane,
                            List<LocalDate> senzaPiano, List<Riga> righe) {
        public Confronto {
            senzaPiano = List.copyOf(senzaPiano);
            righe = List.copyOf(righe);
        }

        public int settimaneConPiano() {
            return settimane - senzaPiano.size();
        }
    }

    // Un pranzo o una cena di un giorno, con le righe (una per ruolo) dei piani salvati.
    private record Fascia(LocalDate giorno, Servizio servizio) {
        boolean serale() {
            return servizio == Servizio.CENA;
        }

        boolean weekend() {
            DayOfWeek g = giorno.getDayOfWeek();
            return g == DayOfWeek.SATURDAY || g == DayOfWeek.SUNDAY;
        }
    }

    // Turni fatti da una persona e servizi in cui era presente (quindi poteva farli).
    private static final class Totali {
        int serali;
        int weekend;
        int totale;
        int seraliPossibili;
        int weekendPossibili;
        boolean conAssenze;
    }

    private final PianoRepository piani;
    private final DipendenteRepository dipendenti;
    private final AssenzaService assenze;

    public ConfrontoEquitaService() {
        this(new PianoRepository(), new DipendenteRepository(), new AssenzaService());
    }

    // Per i test: permette di passare repository finti.
    public ConfrontoEquitaService(PianoRepository piani, DipendenteRepository dipendenti, AssenzaService assenze) {
        this.piani = Objects.requireNonNull(piani);
        this.dipendenti = Objects.requireNonNull(dipendenti);
        this.assenze = Objects.requireNonNull(assenze);
    }

    /** Confronta le settimane che finiscono con quella che inizia il lunedi' ultimoLunedi (compresa). */
    public Confronto confronta(LocalDate ultimoLunedi, int settimane) throws SQLException {
        PianoSettimanale.verificaInizioSettimana(ultimoLunedi);
        if (settimane < 1 || settimane > SETTIMANE_MASSIME) {
            throw new IllegalArgumentException("Scegli da 1 a " + SETTIMANE_MASSIME + " settimane.");
        }
        LocalDate primoLunedi = ultimoLunedi.minusWeeks(settimane - 1L);
        LocalDate ultimoGiorno = ultimoLunedi.plusDays(6);

        Map<Fascia, List<Turno>> fasce = new LinkedHashMap<>();
        List<LocalDate> senzaPiano = new ArrayList<>();
        for (LocalDate lunedi = primoLunedi; !lunedi.isAfter(ultimoLunedi); lunedi = lunedi.plusWeeks(1)) {
            Optional<PianoSettimanale> piano = piani.trova(lunedi);
            if (piano.isEmpty()) {
                senzaPiano.add(lunedi);
            } else {
                for (Turno turno : piano.get().turni()) {
                    fasce.computeIfAbsent(new Fascia(turno.inizio().toLocalDate(), turno.servizio()),
                            f -> new ArrayList<>()).add(turno);
                }
            }
        }

        List<Riga> righe = List.of();
        if (senzaPiano.size() < settimane) {
            // l'ultima cena della domenica puo' finire dopo mezzanotte: si legge fino alla fine reale
            LocalDateTime fine = fasce.values().stream().flatMap(List::stream).map(Turno::fine)
                    .max(Comparator.naturalOrder()).orElse(ultimoGiorno.plusDays(1).atStartOfDay());
            righe = righe(dipendenti.trovaTutti(ultimoGiorno), fasce,
                    assenze.trovaNelPeriodo(primoLunedi.atStartOfDay(), fine));
        }
        return new Confronto(primoLunedi, ultimoGiorno, settimane, senzaPiano, righe);
    }

    private static Totali conta(Dipendente d, Map<Fascia, List<Turno>> fasce, List<Assenza> tutte) {
        List<Assenza> sue = tutte.stream().filter(a -> a.dipendenteId() == d.getId()).toList();
        Totali t = new Totali();
        fasce.forEach((fascia, turni) -> {
            // gli orari che contano sono quelli del suo ruolo, se quel servizio li prevede
            List<Turno> delRuolo = turni.stream().filter(x -> x.ruolo() == d.getRuolo()).toList();
            boolean assente = (delRuolo.isEmpty() ? turni : delRuolo).stream()
                    .anyMatch(x -> sue.stream().anyMatch(a -> a.siSovrappone(x.inizio(), x.fine())));
            if (assente) {
                // vale anche se il piano lo riporta ancora assegnato (assenza approvata dopo il salvataggio)
                t.conAssenze = true;
                return;
            }
            if (fascia.serale()) t.seraliPossibili++;
            if (fascia.weekend()) t.weekendPossibili++;
            for (Turno turno : turni) {
                for (AssegnazioneTurno assegnazione : turno.assegnazioni()) {
                    if (assegnazione.dipendenteId() != d.getId()) continue;
                    t.totale++;
                    if (fascia.serale()) t.serali++;
                    if (fascia.weekend()) t.weekend++;
                }
            }
        });
        return t;
    }

    private static List<Riga> righe(List<Dipendente> tutti, Map<Fascia, List<Turno>> fasce, List<Assenza> assenti) {
        Map<Integer, Totali> totali = new LinkedHashMap<>();
        for (Dipendente d : tutti) {
            totali.put(d.getId(), conta(d, fasce, assenti));
        }
        // Entra nel confronto chi ha un contratto alla fine del periodo (anche con zero turni)
        // e chi, pur avendolo concluso, nel periodo ha lavorato.
        List<Dipendente> confrontati = tutti.stream()
                .filter(d -> d.getContratto() != null || totali.get(d.getId()).totale > 0)
                // l'ordinamento e' stabile: dentro il ruolo resta quello alfabetico del repository
                .sorted(Comparator.comparing(Dipendente::getRuolo))
                .toList();

        List<Riga> righe = new ArrayList<>();
        for (Dipendente d : confrontati) {
            Totali mio = totali.get(d.getId());
            List<Totali> colleghi = confrontati.stream()
                    .filter(c -> c.getRuolo() == d.getRuolo() && aTempoPieno(c))
                    .map(c -> totali.get(c.getId()))
                    .toList();
            Conteggio serali = aTempoPieno(d)
                    ? conteggio(mio.serali, mio.seraliPossibili,
                            colleghi.stream().mapToInt(t -> t.serali).sum(),
                            colleghi.stream().mapToInt(t -> t.seraliPossibili).sum())
                    : new Conteggio(mio.serali, 0, false);
            Conteggio weekend = aTempoPieno(d)
                    ? conteggio(mio.weekend, mio.weekendPossibili,
                            colleghi.stream().mapToInt(t -> t.weekend).sum(),
                            colleghi.stream().mapToInt(t -> t.weekendPossibili).sum())
                    : new Conteggio(mio.weekend, 0, false);
            righe.add(new Riga(d.getId(), d.getNomeCompleto(), d.getRuolo(), d.isPartTime(), mio.conAssenze,
                    serali, weekend, mio.totale));
        }
        return righe;
    }

    // Chi ha concluso il contratto prima della fine del periodo resta in elenco ma fuori dal confronto.
    private static boolean aTempoPieno(Dipendente d) {
        return d.getContratto() != null && !d.isPartTime();
    }

    private static Conteggio conteggio(int turni, int possibili, int sommaRuolo, int possibiliRuolo) {
        if (possibiliRuolo == 0) {
            return new Conteggio(turni, 0, false);
        }
        // media = sommaRuolo * possibili / possibiliRuolo. I confronti restano tra interi,
        // cosi' non ci sono errori di arrotondamento.
        long attesiPerDenominatore = (long) sommaRuolo * possibili;
        boolean oltreSoglia = 100L * turni * possibiliRuolo > (100L + SOGLIA_PERCENTUALE) * attesiPerDenominatore;
        boolean scartoSufficiente =
                (long) turni * possibiliRuolo - attesiPerDenominatore >= (long) SCARTO_MINIMO * possibiliRuolo;
        return new Conteggio(turni, (double) attesiPerDenominatore / possibiliRuolo,
                oltreSoglia && scartoSufficiente);
    }
}
