package it.disagili.turnogiusto.model;

/** Persone aggiuntive necessarie per un ruolo, senza creare anagrafiche o contratti nel DB. */
public record SuggerimentoAssunzione(Ruolo ruolo, int fullTime, int partTime) {
    public static final int ORE_FULL_TIME = 40;
    public static final int ORE_PART_TIME = 20;

    public SuggerimentoAssunzione {
        if (ruolo == null || fullTime < 0 || partTime < 0 || fullTime + partTime == 0) {
            throw new IllegalArgumentException("Indicare un ruolo e almeno una persona da assumere.");
        }
    }

    public int persone() { return fullTime + partTime; }

    public String descrizione() {
        String nome = switch (ruolo) {
            case CUOCO -> persone() == 1 ? "cuoco" : "cuochi";
            case AIUTO_CUOCO -> persone() == 1 ? "aiuto cuoco" : "aiuto cuochi";
            case CAMERIERE -> persone() == 1 ? "cameriere" : "camerieri";
            case LAVAPIATTI -> "lavapiatti";
        };
        String contratti = fullTime > 0 ? fullTime + " full-time da " + ORE_FULL_TIME + " h/settimana" : "";
        if (partTime > 0) {
            if (!contratti.isEmpty()) contratti += " e ";
            contratti += partTime + " part-time da " + ORE_PART_TIME + " h/settimana";
        }
        return "Assumere " + persone() + " " + nome + ": " + contratti + ".";
    }
}
