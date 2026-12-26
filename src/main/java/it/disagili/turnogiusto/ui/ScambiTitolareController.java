package it.disagili.turnogiusto.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Tab;

/** US12 e US16 conservano controller separati. La scheda scelta aggiorna i propri dati. */
public class ScambiTitolareController {
    @FXML private Tab daValutare, storico;
    @FXML private GestioneScambiController codaController;
    @FXML private StoricoScambiController archivioController;

    @FXML private void initialize() {
        daValutare.textProperty().bind(codaController.titoloScheda());
        storico.setOnSelectionChanged(e -> {
            if (storico.isSelected()) archivioController.aggiorna();
        });
        daValutare.setOnSelectionChanged(e -> {
            if (daValutare.isSelected()) codaController.aggiorna();
        });
    }
}
