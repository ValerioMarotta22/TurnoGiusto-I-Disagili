package it.disagili.turnogiusto.model;

import java.util.Objects;

/** Una richiesta con i nomi da mostrare e le informazioni disponibili sugli incarichi. */
public record VoceStoricoScambio(RichiestaScambio richiesta, String richiedente, String destinatario,
                                  String responsabile, String avvisi, Incarichi incarichi) {
    public enum Incarichi {
        ORDINARIO, RICHIEDENTE, DESTINATARIO, ENTRAMBI, ALMENO_UNO, SCONOSCIUTI
    }

    public VoceStoricoScambio {
        Objects.requireNonNull(richiesta);
        Objects.requireNonNull(richiedente);
        Objects.requireNonNull(destinatario);
        Objects.requireNonNull(incarichi);
    }

    public boolean conCaposala() {
        return incarichi != Incarichi.ORDINARIO && incarichi != Incarichi.SCONOSCIUTI;
    }

    public String nomeRichiedente() {
        return richiedente + (incarichi == Incarichi.RICHIEDENTE || incarichi == Incarichi.ENTRAMBI
                ? " · Caposala" : "");
    }

    public String nomeDestinatario() {
        return destinatario + (incarichi == Incarichi.DESTINATARIO || incarichi == Incarichi.ENTRAMBI
                ? " · Caposala" : "");
    }
}
