package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.RichiestaAssenza;
import it.disagili.turnogiusto.model.StatoRichiestaAssenza;
import javafx.scene.control.TableCell;

/** Colore e testo dello stato: il significato resta leggibile anche senza distinguere i colori. */
final class CellaStatoRichiesta extends TableCell<RichiestaAssenza, StatoRichiestaAssenza> {
    @Override protected void updateItem(StatoRichiestaAssenza stato, boolean vuota) {
        super.updateItem(stato, vuota);
        // JavaFX riutilizza le celle: nessun colore deve rimanere dalla riga precedente.
        getStyleClass().removeAll("richiesta-in-attesa", "richiesta-rifiutata", "richiesta-approvata");
        setText(null);
        setAccessibleText(null);
        if (vuota || stato == null) return;
        setText(stato.toString());
        setAccessibleText("Stato della richiesta: " + stato);
        getStyleClass().add(switch (stato) {
            case IN_ATTESA -> "richiesta-in-attesa";
            case RIFIUTATA -> "richiesta-rifiutata";
            case APPROVATA -> "richiesta-approvata";
        });
    }
}
