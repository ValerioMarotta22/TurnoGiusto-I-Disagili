package it.disagili.turnogiusto.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CacheStatiImpossibiliTest {
    @Test void unaCollisioneNonScartaUnoStatoDiverso() {
        var cache = new CacheStatiImpossibili(2, 128);
        // Chiavi diverse con lo stesso hash: confrontare soltanto l'hash darebbe un falso impossibile.
        long[] primo = {0, 31};
        long[] secondo = {1, 0};
        cache.registra(primo);
        assertTrue(cache.contiene(primo));
        assertFalse(cache.contiene(secondo));
        cache.registra(secondo);
        assertTrue(cache.contiene(secondo));
        assertFalse(cache.contiene(primo));
    }

    @Test void laCacheCopiaLaChiaveCheIlChiamanteRiutilizza() {
        var cache = new CacheStatiImpossibili(2, 128);
        long[] riutilizzata = {1, 12};
        cache.registra(riutilizzata);
        riutilizzata[1] = 45;
        assertTrue(cache.contiene(new long[]{1, 12}));
        assertFalse(cache.contiene(riutilizzata));
    }

    @Test void saturareUnaCacheDaUnSoloPostoNonCambiaLeRisposte() {
        var cache = new CacheStatiImpossibili(2, 81);
        long[] stato = new long[2];
        for (int i = 1; i <= 100_000; i++) {
            stato[1] = i;
            assertFalse(cache.contiene(stato));
            cache.registra(stato);
            assertTrue(cache.contiene(stato));
        }
        assertFalse(cache.contiene(new long[]{0, 1}));
    }

    @Test void budgetInsufficienteDisattivaSoloLaMemorizzazione() {
        var cache = new CacheStatiImpossibili(10, 0);
        long[] stato = new long[10];
        cache.registra(stato);
        assertFalse(cache.contiene(stato));
    }
}
