package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.vincoli.VerificaVincoliService;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;

/**
 * Analizza i ruoli scoperti usando gli stessi candidati (contratti, disponibilita e assenze)
 * del generatore. Prima cerca una copertura con l'organico attuale; solo se impossibile
 * prova assunzioni in ordine di numero di persone, poi di ore contrattuali.
 * Le nuove persone sono ipotetiche: disponibili sui turni necessari, senza assenze o storico.
 */
final class AnalisiCoperturaService {
    record Esito(PianoSettimanale piano, List<SuggerimentoAssunzione> assunzioni, List<String> problemi) {}

    private final VerificatoreVincoliUS07 verificatore;

    AnalisiCoperturaService(VerificatoreVincoliUS07 verificatore) { this.verificatore = verificatore; }

    Esito analizza(PianoSettimanale bozza, List<List<Integer>> candidati,
                   List<Contratto> contratti, List<AssegnazioneTurno> confinanti) {
        List<Turno> risultato = new ArrayList<>(bozza.turni());
        List<SuggerimentoAssunzione> assunzioni = new ArrayList<>();
        List<String> problemi = new ArrayList<>();
        for (Ruolo ruolo : Ruolo.values()) {
            List<Integer> indici = new ArrayList<>();
            for (int i = 0; i < bozza.turni().size(); i++) {
                if (bozza.turni().get(i).ruolo() == ruolo) indici.add(i);
            }
            if (indici.stream().noneMatch(i -> bozza.turni().get(i).postiScoperti() > 0)) continue;
            List<Turno> turni = indici.stream().map(bozza.turni()::get).toList();
            // Il modello settimanale prevede due servizi per giorno e per ruolo.
            if (turni.size() > 14) {
                problemi.add("Analisi delle assunzioni non eseguibile per " + ruolo + ": oltre 14 servizi settimanali.");
                continue;
            }
            int[] minuti = minutiCombinazioni(turni);
            int[] richiesti = turni.stream().mapToInt(Turno::postiRichiesti).toArray();
            var vincoli = new VerificaVincoliService();
            int[] quota = turni.stream().mapToInt(t -> ruolo == Ruolo.CAMERIERE
                    ? vincoli.calcolaMassimoPartTime(t.postiRichiesti()) : t.postiRichiesti()).toArray();
            List<Integer> persone = indici.stream().flatMap(i -> candidati.get(i).stream()).distinct().sorted().toList();
            List<RicercaCopertura.Profilo> profili = new ArrayList<>();
            for (int id : persone) {
                int disponibili = 0;
                for (int t = 0; t < turni.size(); t++) {
                    if (candidati.get(indici.get(t)).contains(id)) disponibili |= 1 << t;
                }
                var propriContratti = contratti.stream().filter(c -> c.getDipendenteId() == id).toList();
                profili.add(profilo(bozza.inizioSettimana(), turni, id, disponibili, propriContratti,
                        confinanti.stream().filter(a -> a.dipendenteId() == id).toList(), minuti));
            }
            var copertura = new RicercaCopertura(profili, richiesti, quota, minuti).cerca();
            if (copertura.isPresent()) {
                // Una ricerca locale puo lasciare buchi evitabili: mostriamo la soluzione completa trovata.
                for (int t = 0; t < turni.size(); t++) {
                    Turno riga = turni.get(t);
                    List<AssegnazioneTurno> assegnazioni = new ArrayList<>();
                    for (int p = 0; p < persone.size(); p++) {
                        if ((copertura.get()[p] & (1 << t)) != 0) {
                            assegnazioni.add(new AssegnazioneTurno(persone.get(p), riga.inizio(), riga.fine()));
                        }
                    }
                    risultato.set(indici.get(t), new Turno(riga.servizio(), ruolo, riga.inizio(), riga.fine(),
                            riga.postiRichiesti(), assegnazioni));
                }
                continue;
            }

            // Il profilo ipotetico usa un ID locale; non entra mai nella bozza o nei repository.
            int tutti = (1 << turni.size()) - 1;
            var ft = profiloNuovo(bozza.inizioSettimana(), turni, TipoContratto.FULL_TIME,
                    SuggerimentoAssunzione.ORE_FULL_TIME, tutti, minuti);
            var pt = profiloNuovo(bozza.inizioSettimana(), turni, TipoContratto.PART_TIME,
                    SuggerimentoAssunzione.ORE_PART_TIME, tutti, minuti);
            boolean turniCopribili = true;
            for (int t = 0; t < turni.size(); t++) turniCopribili &= ft.combinazioni().get(1 << t);
            if (!turniCopribili) {
                problemi.add("Il ruolo " + ruolo + " ha turni incompatibili con i vincoli anche per un nuovo full-time. Correggere gli orari.");
                continue;
            }
            int massimo = Arrays.stream(richiesti).sum(); // Una persona full-time per posto e' sempre sufficiente.
            boolean trovata = false;
            for (int numero = 1; numero <= massimo && !trovata; numero++) {
                for (int fullTime = 0; fullTime <= numero; fullTime++) {
                    List<RicercaCopertura.Profilo> prova = new ArrayList<>(profili);
                    prova.addAll(Collections.nCopies(fullTime, ft));
                    prova.addAll(Collections.nCopies(numero - fullTime, pt));
                    if (new RicercaCopertura(prova, richiesti, quota, minuti).cerca().isPresent()) {
                        assunzioni.add(new SuggerimentoAssunzione(ruolo, fullTime, numero - fullTime));
                        trovata = true;
                        break;
                    }
                }
            }
        }
        return new Esito(new PianoSettimanale(bozza.inizioSettimana(), risultato),
                List.copyOf(assunzioni), List.copyOf(problemi));
    }

    private RicercaCopertura.Profilo profiloNuovo(LocalDate lunedi, List<Turno> turni,
                                                 TipoContratto tipo, int ore, int disponibili, int[] minuti) {
        var contratto = new Contratto(1, 1, tipo, ore, BigDecimal.ONE, lunedi, null);
        return profilo(lunedi, turni, 1, disponibili, List.of(contratto), List.of(), minuti);
    }

    private RicercaCopertura.Profilo profilo(LocalDate lunedi, List<Turno> turni, int id,
                                           int disponibili, List<Contratto> contratti,
                                           List<AssegnazioneTurno> confinanti, int[] minuti) {
        boolean partTime = contratti.stream().anyMatch(c -> c.isValidoIl(lunedi)
                && c.getTipoContratto() == TipoContratto.PART_TIME);
        BitSet validi = new BitSet(minuti.length);
        validi.set(0);
        for (int mask = 1; mask < minuti.length; mask++) {
            if ((mask & disponibili) != mask || !validi.get(mask ^ Integer.highestOneBit(mask))) continue;
            List<AssegnazioneTurno> proposta = new ArrayList<>();
            for (int t = 0; t < turni.size(); t++) {
                if ((mask & (1 << t)) != 0) proposta.add(new AssegnazioneTurno(id, turni.get(t).inizio(), turni.get(t).fine()));
            }
            boolean sovrapposti = false;
            for (int i = 0; i < proposta.size(); i++) {
                for (int j = 0; j < i; j++) sovrapposti |= proposta.get(i).siSovrappone(proposta.get(j));
            }
            if (!sovrapposti && verificatore.verifica(lunedi, proposta, confinanti, contratti).isEmpty()) validi.set(mask);
        }
        return new RicercaCopertura.Profilo(validi, partTime, minuti);
    }

    private int[] minutiCombinazioni(List<Turno> turni) {
        int[] minuti = new int[1 << turni.size()];
        for (int mask = 1; mask < minuti.length; mask++) {
            int bit = Integer.lowestOneBit(mask);
            Turno turno = turni.get(Integer.numberOfTrailingZeros(bit));
            minuti[mask] = minuti[mask ^ bit] + Math.toIntExact(Duration.between(turno.inizio(), turno.fine()).toMinutes());
        }
        return minuti;
    }
}
