package it.disagili.turnogiusto.service;

/**
 * Cache a memoria fissa: ricorda solo stati gia dimostrati impossibili.
 * Se due stati occupano la stessa posizione, il piu recente sostituisce il precedente.
 * Dimenticare uno stato causa al massimo un ricalcolo: non cambia l'esito della ricerca.
 */
final class CacheStatiImpossibili {
    static final int BUDGET_BYTE = 4 * 1024 * 1024;
    private final int lunghezza;
    private final long[] stati;
    private final boolean[] occupati;

    CacheStatiImpossibili(int lunghezza) { this(lunghezza, BUDGET_BYTE); }

    // Il budget ridotto permette di provare collisioni e sostituzioni nei test.
    CacheStatiImpossibili(int lunghezza, int budgetByte) {
        if (lunghezza < 1 || budgetByte < 0) throw new IllegalArgumentException("Dimensioni della cache non valide.");
        this.lunghezza = lunghezza;
        // Riserva anche spazio per le intestazioni degli array; zero posti disattiva solo la cache.
        int posti = Integer.highestOneBit((int) (Math.max(0L, budgetByte - 64L) / (Long.BYTES * (long) lunghezza + 1)));
        stati = new long[posti * lunghezza];
        occupati = new boolean[posti];
    }

    boolean contiene(long[] stato) {
        if (occupati.length == 0) return false;
        int posto = posizione(stato);
        if (!occupati[posto]) return false;
        int inizio = posto * lunghezza;
        // L'hash serve solo a scegliere il posto: si confronta SEMPRE la chiave completa.
        // Una collisione non deve mai far scartare una soluzione possibile.
        for (int i = 0; i < lunghezza; i++) if (stati[inizio + i] != stato[i]) return false;
        return true;
    }

    void registra(long[] stato) {
        if (occupati.length == 0) return;
        int posto = posizione(stato);
        System.arraycopy(stato, 0, stati, posto * lunghezza, lunghezza);
        occupati[posto] = true;
    }

    private int posizione(long[] stato) {
        int hash = 1;
        for (long valore : stato) hash = 31 * hash + Long.hashCode(valore);
        hash ^= hash >>> 16;
        return hash & (occupati.length - 1);
    }
}
