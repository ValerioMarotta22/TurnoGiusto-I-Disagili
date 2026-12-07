package it.disagili.turnogiusto.model;

public enum StatoRichiestaAssenza {
    IN_ATTESA("In attesa"), APPROVATA("Approvata"), RIFIUTATA("Rifiutata");
    private final String etichetta;
    StatoRichiestaAssenza(String etichetta) { this.etichetta = etichetta; }
    @Override public String toString() { return etichetta; }
}
