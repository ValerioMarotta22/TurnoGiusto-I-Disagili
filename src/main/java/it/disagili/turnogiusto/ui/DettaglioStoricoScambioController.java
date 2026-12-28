package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import java.time.format.DateTimeFormatter;

/** Dettaglio di sola lettura. Usa sempre gli orari originali conservati dalla richiesta. */
public class DettaglioStoricoScambioController {
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");
    @FXML private Label titolo, info, prima, dopo, motivo, decisione, avvisi;

    void mostra(VoceStoricoScambio voce) {
        var r = voce.richiesta();
        titolo.setText("Scambio n. " + r.id() + " · " + StoricoScambiController.descrivi(r.stato()));
        info.setText("Richiesto il " + r.dataRichiesta().format(DATA) + " · " + StoricoScambiController.tipologia(voce));
        prima.setText(riga(voce.nomeRichiedente(), r.turnoRichiedente()) + "\n"
                + riga(voce.nomeDestinatario(), r.turnoDestinatario()));
        dopo.setVisible(r.approvata());
        dopo.setManaged(r.approvata());
        if (r.approvata()) dopo.setText("Dopo lo scambio\n" + riga(voce.richiedente(), r.turnoDestinatario())
                + "\n" + riga(voce.destinatario(), r.turnoRichiedente()));
        motivo.setText(r.motivazione() == null || r.motivazione().isBlank() ? "Non indicata" : r.motivazione());
        String testo = StoricoScambiController.descrivi(r.stato());
        if (voce.responsabile() != null) testo += " · " + voce.responsabile();
        if (r.dataDecisione() != null) testo += " · " + r.dataDecisione().format(DATA);
        if (r.motivazioneRifiuto() != null) testo += "\n" + r.motivazioneRifiuto();
        decisione.setText(testo);
        boolean presenti = voce.avvisi() != null && !voce.avvisi().isBlank();
        avvisi.setVisible(presenti);
        avvisi.setManaged(presenti);
        if (presenti) avvisi.setText("Avvisi confermati\n" + voce.avvisi());
    }

    private static String riga(String nome, RiferimentoTurno turno) {
        String fine = turno.fine().toLocalDate().equals(turno.inizio().toLocalDate())
                ? turno.fine().toLocalTime().toString() : turno.fine().format(DATA);
        return nome + " · " + turno.ruolo() + " · " + turno.servizio() + " · "
                + turno.inizio().format(DATA) + " – " + fine;
    }

    @FXML private void chiudi() { titolo.getScene().getWindow().hide(); }
}
