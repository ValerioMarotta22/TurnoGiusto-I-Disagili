package it.disagili.turnogiusto.service;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RicercaCoperturaTest {
    @Test void ricercaConPotatureEquivaleAlProdottoCompletoDelleCombinazioni() {
        Random casuale = new Random(60420);
        for (int caso = 0; caso < 300; caso++) {
            int turni = 1 + casuale.nextInt(5);
            int[] minuti = new int[1 << turni];
            int[] durate = new int[turni];
            for (int t = 0; t < turni; t++) durate[t] = caso % 3 == 0 ? 60 : (1 + casuale.nextInt(14)) * 30;
            for (int mask = 1; mask < minuti.length; mask++) {
                int bit = Integer.lowestOneBit(mask);
                minuti[mask] = minuti[mask ^ bit] + durate[Integer.numberOfTrailingZeros(bit)];
            }
            List<RicercaCopertura.Profilo> profili = new ArrayList<>();
            for (int p = 0; p < 1 + casuale.nextInt(5); p++) {
                BitSet validi = new BitSet();
                validi.set(0);
                for (int tentativo = 0; tentativo < 3; tentativo++) {
                    int massimo = casuale.nextInt(1 << turni);
                    for (int mask = massimo; mask > 0; mask = (mask - 1) & massimo) validi.set(mask);
                }
                profili.add(new RicercaCopertura.Profilo(validi, casuale.nextBoolean(), minuti));
            }
            int[] richiesti = new int[turni];
            int[] quota = new int[turni];
            for (int t = 0; t < turni; t++) {
                richiesti[t] = 1 + casuale.nextInt(3);
                quota[t] = casuale.nextInt(richiesti[t] + 1);
            }
            boolean atteso = enumera(profili, 0, richiesti.clone(), quota.clone());
            // Stesso problema senza cache, con frequenti collisioni e con il budget normale.
            // Il limite di memoria non deve trasformarsi in un limite alla ricerca esatta.
            for (int budget : new int[]{0, 128, CacheStatiImpossibili.BUDGET_BYTE}) {
                var trovato = new RicercaCopertura(profili, richiesti, quota, minuti, budget).cerca();
                assertEquals(atteso, trovato.isPresent(), "Caso " + caso + ", budget " + budget);
                if (trovato.isPresent()) {
                    int[] conteggi = new int[turni];
                    int[] pt = new int[turni];
                    for (int p = 0; p < profili.size(); p++) {
                        int mask = trovato.get()[p];
                        assertTrue(profili.get(p).combinazioni().get(mask));
                        for (int t = 0; t < turni; t++) if ((mask & (1 << t)) != 0) {
                            conteggi[t]++;
                            if (profili.get(p).partTime()) pt[t]++;
                        }
                    }
                    assertArrayEquals(richiesti, conteggi);
                    for (int t = 0; t < turni; t++) assertTrue(pt[t] <= quota[t]);
                }
            }
        }
    }

    // Oracolo indipendente: prova il prodotto dei profili di tutte le persone, senza memo o simmetrie.
    private boolean enumera(List<RicercaCopertura.Profilo> profili, int persona, int[] mancanti, int[] quota) {
        if (persona == profili.size()) return Arrays.stream(mancanti).allMatch(n -> n == 0);
        var profilo = profili.get(persona);
        for (int mask = profilo.combinazioni().nextSetBit(0); mask >= 0; mask = profilo.combinazioni().nextSetBit(mask + 1)) {
            int[] dopo = mancanti.clone();
            int[] ptDopo = quota.clone();
            for (int t = 0; t < dopo.length; t++) if ((mask & (1 << t)) != 0) {
                dopo[t]--;
                if (profilo.partTime()) ptDopo[t]--;
            }
            if (Arrays.stream(dopo).anyMatch(n -> n < 0) || Arrays.stream(ptDopo).anyMatch(n -> n < 0)) continue;
            if (enumera(profili, persona + 1, dopo, ptDopo)) return true;
        }
        return false;
    }
}
