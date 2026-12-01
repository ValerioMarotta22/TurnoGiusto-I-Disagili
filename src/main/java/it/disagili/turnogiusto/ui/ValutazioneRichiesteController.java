package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.sql.SQLException;

/** US11: la schermata presenta le richieste, il service decide e salva. */
public class ValutazioneRichiesteController {
    @FXML private TableView<RichiestaAssenza> tabella;
    @FXML private TextArea nota;
    @FXML private Button approva;
    @FXML private Button rifiuta;
    @FXML private Button aggiorna;
    @FXML private Label messaggio;
    private final ValutazioneRichiesteService service;
    private final Utente utente;

    public ValutazioneRichiesteController() {
        this(new ValutazioneRichiesteService(), SessioneUtente.corrente().orElse(null));
    }

    ValutazioneRichiesteController(ValutazioneRichiesteService service, Utente utente) {
        this.service = service;
        this.utente = utente;
    }

    @FXML private void initialize() {
        TabellaRichiesteAssenza.configura(tabella, true);
        tabella.getSelectionModel().selectedItemProperty().addListener((o, prima, scelta) -> {
            nota.setText(scelta == null ? "" : scelta.notaValutazione());
            aggiornaPulsanti();
        });
        aggiornaPulsanti();
        aggiorna.setDisable(!Autorizzazioni.consentita(utente, Funzione.VALUTA_RICHIESTE));
        if (!aggiorna.isDisabled()) onAggiorna();
        else messaggio.setText("Questa pagina è riservata al titolare.");
    }

    private void aggiornaPulsanti() {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        boolean attiva = Autorizzazioni.consentita(utente, Funzione.VALUTA_RICHIESTE)
                && scelta != null && scelta.stato() == StatoRichiestaAssenza.IN_ATTESA;
        approva.setDisable(!attiva);
        rifiuta.setDisable(!attiva);
        nota.setDisable(!attiva);
    }

    @FXML private void onApprova() { valuta(StatoRichiestaAssenza.APPROVATA); }
    @FXML private void onRifiuta() { valuta(StatoRichiestaAssenza.RIFIUTATA); }

    private void valuta(StatoRichiestaAssenza esito) {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        if (scelta == null) { messaggio.setText("Seleziona una richiesta."); return; }
        try {
            service.valuta(utente, scelta.id(), esito, nota.getText());
            boolean aggiornato = carica();
            messaggio.setText("Richiesta #" + scelta.id() + ": " + esito + "."
                    + (esito == StatoRichiestaAssenza.APPROVATA ? " Assenza registrata per le nuove pianificazioni." : "")
                    + (aggiornato ? "" : " Elenco non aggiornato: premi Aggiorna."));
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            messaggio.setText(e.getMessage());
        } catch (SQLException e) {
            messaggio.setText("Valutazione non riuscita. Controlla il collegamento al database e aggiorna l'elenco.");
        }
    }

    @FXML private void onAggiorna() {
        if (carica()) messaggio.setText("Seleziona una richiesta in attesa per approvarla o rifiutarla.");
    }

    private boolean carica() {
        try {
            tabella.getItems().setAll(service.richieste(utente));
            tabella.getSelectionModel().clearSelection();
            aggiornaPulsanti();
            return true;
        } catch (SQLException | SecurityException e) {
            tabella.getItems().clear();
            aggiornaPulsanti();
            messaggio.setText("Impossibile leggere le richieste. Verifica accesso e database.");
            return false;
        }
    }
}
