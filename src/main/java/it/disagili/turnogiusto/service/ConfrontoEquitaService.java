package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AssegnazioneTurno;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
 */
public class ConfrontoEquitaService {

    public static final int SETTIMANE_PREDEFINITE = 4;
    public static final int SETTIMANE_MASSIME = 12;
    public static final int SOGLIA_PERCENTUALE = 50;
    public static final int SCARTO_MINIMO = 2;

    /** Un conteggio di un dipendente, con la media del suo ruolo (0 per chi e' fuori dal confronto). */
    public record Conteggio(int turni, double mediaRuolo, boolean squilibrio) {
    }

    public record Riga(int dipendenteId, String nome, Ruolo ruolo, boolean partTime,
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

    // Quanti turni di ciascun tipo ha una persona.
    private static final class Totali {
        int serali;
        int weekend;
        int totale;
    }

    private final PianoRepository piani;
    private final DipendenteRepository dipendenti;

    public ConfrontoEquitaService() {
        this(new PianoRepository(), new DipendenteRepository());
    }

    // Per i test: permette di passare repository finti.
    public ConfrontoEquitaService(PianoRepository piani, DipendenteRepository dipendenti) {
        this.piani = Objects.requireNonNull(piani);
        this.dipendenti = Objects.requireNonNull(dipendenti);
    }

    /** Confronta le settimane che finiscono con quella che inizia il lunedi' ultimoLunedi (compresa). */
    public Confronto confronta(LocalDate ultimoLunedi, int settimane) throws SQLException {
        PianoSettimanale.verificaInizioSettimana(ultimoLunedi);
        if (settimane < 1 || settimane > SETTIMANE_MASSIME) {
            throw new IllegalArgumentException("Scegli da 1 a " + SETTIMANE_MASSIME + " settimane.");
        }
        LocalDate primoLunedi = ultimoLunedi.minusWeeks(settimane - 1L);
        LocalDate ultimoGiorno = ultimoLunedi.plusDays(6);

        Map<Integer, Totali> totali = new HashMap<>();
        List<LocalDate> senzaPiano = new ArrayList<>();
        for (LocalDate lunedi = primoLunedi; !lunedi.isAfter(ultimoLunedi); lunedi = lunedi.plusWeeks(1)) {
            Optional<PianoSettimanale> piano = piani.trova(lunedi);
            if (piano.isEmpty()) {
                senzaPiano.add(lunedi);
            } else {
                conta(piano.get(), totali);
            }
        }

        List<Riga> righe = senzaPiano.size() == settimane
                ? List.of()
                : righe(dipendenti.trovaTutti(ultimoGiorno), totali);
        return new Confronto(primoLunedi, ultimoGiorno, settimane, senzaPiano, righe);
    }

    private static void conta(PianoSettimanale piano, Map<Integer, Totali> totali) {
        for (Turno turno : piano.turni()) {
            DayOfWeek giorno = turno.inizio().getDayOfWeek();
            boolean serale = turno.servizio() == Servizio.CENA;
            boolean weekend = giorno == DayOfWeek.SATURDAY || giorno == DayOfWeek.SUNDAY;
            for (AssegnazioneTurno assegnazione : turno.assegnazioni()) {
                Totali t = totali.computeIfAbsent(assegnazione.dipendenteId(), id -> new Totali());
                t.totale++;
                if (serale) t.serali++;
                if (weekend) t.weekend++;
            }
        }
    }

    private static List<Riga> righe(List<Dipendente> tutti, Map<Integer, Totali> totali) {
        // Entra nel confronto chi ha un contratto alla fine del periodo (anche con zero turni)
        // e chi, pur avendolo concluso, nel periodo ha lavorato.
        List<Dipendente> confrontati = tutti.stream()
                .filter(d -> d.getContratto() != null || totali.containsKey(d.getId()))
                // l'ordinamento e' stabile: dentro il ruolo resta quello alfabetico del repository
                .sorted(Comparator.comparing(Dipendente::getRuolo))
                .toList();

        Totali nessuno = new Totali();
        List<Riga> righe = new ArrayList<>();
        for (Dipendente d : confrontati) {
            Totali mio = totali.getOrDefault(d.getId(), nessuno);
            List<Totali> colleghi = confrontati.stream()
                    .filter(c -> c.getRuolo() == d.getRuolo() && aTempoPieno(c))
                    .map(c -> totali.getOrDefault(c.getId(), nessuno))
                    .toList();
            Conteggio serali = aTempoPieno(d)
                    ? conteggio(mio.serali, colleghi.stream().mapToInt(t -> t.serali).sum(), colleghi.size())
                    : new Conteggio(mio.serali, 0, false);
            Conteggio weekend = aTempoPieno(d)
                    ? conteggio(mio.weekend, colleghi.stream().mapToInt(t -> t.weekend).sum(), colleghi.size())
                    : new Conteggio(mio.weekend, 0, false);
            righe.add(new Riga(d.getId(), d.getNomeCompleto(), d.getRuolo(), d.isPartTime(),
                    serali, weekend, mio.totale));
        }
        return righe;
    }

    // Chi ha concluso il contratto prima della fine del periodo resta in elenco ma fuori dal confronto.
    private static boolean aTempoPieno(Dipendente d) {
        return d.getContratto() != null && !d.isPartTime();
    }

    private static Conteggio conteggio(int turni, int sommaRuolo, int persone) {
        // I confronti sono tra interi (media = somma / persone), cosi' non ci sono errori di arrotondamento.
        boolean oltreSoglia = 100L * turni * persone > (100L + SOGLIA_PERCENTUALE) * sommaRuolo;
        boolean scartoSufficiente = (long) turni * persone - sommaRuolo >= (long) SCARTO_MINIMO * persone;
        return new Conteggio(turni, (double) sommaRuolo / persone, oltreSoglia && scartoSufficiente);
    }
}
