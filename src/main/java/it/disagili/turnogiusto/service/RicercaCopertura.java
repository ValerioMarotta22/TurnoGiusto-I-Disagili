package it.disagili.turnogiusto.service;

import java.util.*;

/**
 * Ricerca completa per un solo ruolo. Ogni bit rappresenta uno dei (al massimo) 14 turni.
 * I profili contengono solo combinazioni gia validate da US07. La ricerca sceglie una
 * combinazione per persona e controlla fabbisogno e quota part-time per ciascuna riga.
 * Nessun limite di tentativi: un risultato vuoto significa che le combinazioni sono esaurite.
 */
final class RicercaCopertura {
    static final class Profilo {
        private final BitSet combinazioni;
        private final boolean partTime;
        private final int[] minutiMassimi;
        private final int[] minutiEntro;
        private final int[] pesi;
        private final int[] pesiMassimi;
        private final int[] pesiEntro;

        Profilo(BitSet combinazioni, boolean partTime, int[] minuti) {
            this.combinazioni = (BitSet) combinazioni.clone();
            this.partTime = partTime;
            this.minutiMassimi = massimi(combinazioni, minuti);
            this.minutiEntro = massimiEntro(combinazioni, minuti);
            int durataMassima = durataMassima(minuti);
            pesi = new int[minuti.length];
            for (int mask = 0; mask < minuti.length; mask++) {
                // Ai full-time diamo lo stesso peso per ogni servizio. Ai part-time le ore reali.
                // Cosi si rileva anche la carenza di full-time dovuta alla quota, prima di enumerare i turni.
                pesi[mask] = partTime ? minuti[mask] : Integer.bitCount(mask) * durataMassima;
            }
            pesiMassimi = massimi(combinazioni, pesi);
            pesiEntro = massimiEntro(combinazioni, pesi);
        }
        BitSet combinazioni() { return combinazioni; }
        boolean partTime() { return partTime; }
        int[] minutiMassimi() { return minutiMassimi; }
        private static int durataMassima(int[] minuti) {
            int massimo = 0;
            for (int bit = 1; bit < minuti.length; bit <<= 1) massimo = Math.max(massimo, minuti[bit]);
            return massimo;
        }

        private static int[] massimiEntro(BitSet validi, int[] valori) {
            int[] massimi = new int[valori.length];
            for (int mask = validi.nextSetBit(0); mask >= 0; mask = validi.nextSetBit(mask + 1)) massimi[mask] = valori[mask];
            // Massimo utilizzabile scegliendo solo fra i servizi ancora aperti e quelli gia assegnati.
            for (int bit = 1; bit < valori.length; bit <<= 1) {
                for (int mask = 0; mask < valori.length; mask++) {
                    if ((mask & bit) != 0) massimi[mask] = Math.max(massimi[mask], massimi[mask ^ bit]);
                }
            }
            return massimi;
        }
        private static int[] massimi(BitSet validi, int[] minuti) {
            int[] massimi = new int[minuti.length];
            for (int mask = validi.nextSetBit(0); mask >= 0; mask = validi.nextSetBit(mask + 1)) {
                massimi[mask] = minuti[mask];
            }
            // Per ogni insieme gia assegnato, massimo monte ore di una sua estensione valida.
            for (int bit = 1; bit < minuti.length; bit <<= 1) {
                for (int mask = 0; mask < minuti.length; mask++) {
                    if ((mask & bit) == 0) massimi[mask] = Math.max(massimi[mask], massimi[mask | bit]);
                }
            }
            return massimi;
        }
    }

    private final List<Profilo> profili;
    private final int[] richiesti;
    private final int[] quota;
    private final int[] minuti;
    private final int[] assegnati;
    private final int[] gruppi;
    private final CacheStatiImpossibili impossibili;
    private final long[][] statiPerLivello;
    private final int durataMassima;

    RicercaCopertura(List<Profilo> profili, int[] richiesti, int[] quota, int[] minuti) {
        this(profili, richiesti, quota, minuti, CacheStatiImpossibili.BUDGET_BYTE);
    }

    RicercaCopertura(List<Profilo> profili, int[] richiesti, int[] quota, int[] minuti, int budgetCache) {
        this.profili = List.copyOf(profili);
        this.richiesti = richiesti.clone();
        this.quota = quota.clone();
        this.minuti = minuti;
        durataMassima = Profilo.durataMassima(minuti);
        assegnati = new int[profili.size()];
        gruppi = new int[profili.size()];
        impossibili = new CacheStatiImpossibili(profili.size() + 1, budgetCache);
        // Si riusa una chiave per livello, invece di creare stringhe e array per ogni tentativo.
        // Un figlio chiude sempre un servizio in piu: non sovrascrive la chiave del genitore.
        statiPerLivello = new long[richiesti.length + 1][profili.size() + 1];
        // Persone con le stesse combinazioni sono intercambiabili, anche con ID diversi.
        for (int i = 0; i < profili.size(); i++) {
            gruppi[i] = i;
            for (int j = 0; j < i; j++) {
                if (profili.get(i).partTime() == profili.get(j).partTime()
                        && profili.get(i).combinazioni().equals(profili.get(j).combinazioni())) {
                    gruppi[i] = gruppi[j];
                    break;
                }
            }
        }
    }

    Optional<int[]> cerca() {
        return completa(0) ? Optional.of(assegnati.clone()) : Optional.empty();
    }

    private boolean completa(int chiusi) {
        if (chiusi == (1 << richiesti.length) - 1) return true;
        long oreResidue = 0;
        long pesoResiduo = 0;
        int aperti = ((1 << richiesti.length) - 1) ^ chiusi;
        for (int i = 0; i < profili.size(); i++) {
            Profilo profilo = profili.get(i);
            int assegnato = assegnati[i];
            // Due limiti superiori sicuri: mantenere gli assegnati ed escludere i servizi gia chiusi.
            // Non sommiamo piu capacita che potrebbe essere spesa soltanto in servizi gia riempiti.
            oreResidue += Math.min(profilo.minutiMassimi[assegnato], profilo.minutiEntro[assegnato | aperti]) - minuti[assegnato];
            pesoResiduo += Math.min(profilo.pesiMassimi[assegnato], profilo.pesiEntro[assegnato | aperti]) - profilo.pesi[assegnato];
        }
        long necessari = 0;
        long pesoNecessario = 0;
        int scelta = -1;
        int margineMinimo = Integer.MAX_VALUE;
        for (int turno = 0; turno < richiesti.length; turno++) {
            int bit = 1 << turno;
            if ((chiusi & bit) != 0) continue;
            necessari += (long) richiesti[turno] * minuti[bit];
            // Ogni servizio pesa durataMassima; solo i part-time possono ridurre il peso,
            // al massimo per i posti concessi dalla quota. Se manca questo minimo, la prova e impossibile.
            pesoNecessario += (long) richiesti[turno] * durataMassima
                    - (long) Math.min(quota[turno], richiesti[turno]) * (durataMassima - minuti[bit]);
            int fullTime = 0;
            int partTime = 0;
            for (int i = 0; i < profili.size(); i++) {
                if (profili.get(i).combinazioni().get(assegnati[i] | bit)) {
                    if (profili.get(i).partTime()) partTime++; else fullTime++;
                }
            }
            int margine = fullTime + Math.min(partTime, quota[turno]) - richiesti[turno];
            if (margine < 0) return false;
            // Prima il servizio con meno alternative: non limita le combinazioni esplorate.
            if (margine < margineMinimo) { scelta = turno; margineMinimo = margine; }
        }
        if (necessari > oreResidue || pesoNecessario > pesoResiduo) return false;
        long[] stato = stato(chiusi);
        if (impossibili.contiene(stato)) return false;
        if (riempi(scelta, richiesti[scelta], 0, 0, chiusi)) return true;
        impossibili.registra(stato);
        return false;
    }

    private boolean riempi(int turno, int mancanti, int da, int partTime, int chiusi) {
        int bit = 1 << turno;
        if (mancanti == 0) return completa(chiusi | bit);
        if (profili.size() - da < mancanti) return false;
        for (int i = da; i < profili.size(); i++) {
            Profilo profilo = profili.get(i);
            int nuoviPartTime = partTime + (profilo.partTime() ? 1 : 0);
            if (nuoviPartTime > quota[turno] || !profilo.combinazioni().get(assegnati[i] | bit)) continue;
            // Stesse alternative e stessi turni gia assegnati: basta provare il primo collega.
            // Il confronto diretto evita un HashSet e oggetti Long in ogni chiamata ricorsiva.
            boolean equivalenteGiaProvato = false;
            for (int j = da; j < i; j++) {
                if (gruppi[j] == gruppi[i] && assegnati[j] == assegnati[i]) {
                    equivalenteGiaProvato = true;
                    break;
                }
            }
            if (equivalenteGiaProvato) continue;
            assegnati[i] |= bit;
            if (riempi(turno, mancanti - 1, i + 1, nuoviPartTime, chiusi)) return true;
            assegnati[i] ^= bit;
        }
        return false;
    }

    private long[] stato(int chiusi) {
        // Ordine canonico entro ciascun gruppo: evita di riprovare permutazioni di colleghi identici.
        long[] codici = statiPerLivello[Integer.bitCount(chiusi)];
        codici[0] = chiusi;
        for (int i = 0; i < assegnati.length; i++) codici[i + 1] = ((long) gruppi[i] << 32) | assegnati[i];
        Arrays.sort(codici, 1, codici.length);
        return codici;
    }
}
