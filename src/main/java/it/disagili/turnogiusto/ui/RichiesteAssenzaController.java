package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeParseException;

/** US10: invio e consultazione del proprio esito. Le autorizzazioni sono ricontrollate dal service. */
public class RichiesteAssenzaController {
    @FXML private ComboBox<TipoAssenza> tipo;
    @FXML private DatePicker dal;
    @FXML private DatePicker al;
    @FXML private TextField oraInizio;
    @FXML private TextField oraFine;
    @FXML private TextArea motivo;
    @FXML private Button invia;
    @FXML private Button aggiorna;
    @FXML private TableView<RichiestaAssenza> tabella;
    @FXML private Label messaggio;
    private final RichiestaAssenzaService service;
    private final Utente utente;

    public RichiesteAssenzaController() {
        this(new RichiestaAssenzaService(), SessioneUtente.corrente().orElse(null));
    }

    RichiesteAssenzaController(RichiestaAssenzaService service, Utente utente) {
        this.service = service;
        this.utente = utente;
    }

    @FXML private void initialize() {
        TabellaRichiesteAssenza.configura(tabella, false);
        tipo.getItems().setAll(TipoAssenza.FERIE, TipoAssenza.PERMESSO);
        tipo.setValue(TipoAssenza.FERIE);
        oraInizio.disableProperty().bind(tipo.valueProperty().isNotEqualTo(TipoAssenza.PERMESSO));
        oraFine.disableProperty().bind(tipo.valueProperty().isNotEqualTo(TipoAssenza.PERMESSO));
        dal.setValue(LocalDate.now());
        al.setValue(LocalDate.now());
        boolean consentita = Autorizzazioni.consentita(utente, Funzione.LE_MIE_RICHIESTE);
        invia.setDisable(!consentita);
        aggiorna.setDisable(!consentita);
        if (consentita) onAggiorna();
        else messaggio.setText("Questa pagina è riservata ai dipendenti.");
    }

    @FXML private void onInvia() {
        try {
            if (dal.getValue() == null || al.getValue() == null) {
                throw new IllegalArgumentException("Indica entrambe le date.");
            }
            LocalDateTime inizio;
            LocalDateTime fine;
            if (tipo.getValue() == TipoAssenza.FERIE) {
                inizio = dal.getValue().atStartOfDay();
                fine = al.getValue().plusDays(1).atStartOfDay();
            } else {
                inizio = dal.getValue().atTime(LocalTime.parse(oraInizio.getText().trim()));
                fine = al.getValue().atTime(LocalTime.parse(oraFine.getText().trim()));
            }
            int id = service.invia(utente, tipo.getValue(), inizio, fine, motivo.getText());
            motivo.clear();
            boolean aggiornato = carica();
            messaggio.setText("Richiesta #" + id + " inviata, in attesa di valutazione."
                    + (aggiornato ? "" : " Elenco non aggiornato: premi Aggiorna."));
        } catch (DateTimeParseException e) {
            messaggio.setText("Indica gli orari nel formato HH:mm, per esempio 09:30.");
        } catch (IllegalArgumentException | SecurityException e) {
            messaggio.setText(e.getMessage());
        } catch (SQLException e) {
            messaggio.setText("Invio non riuscito. Controlla il collegamento al database.");
        }
    }

    @FXML private void onAggiorna() {
        if (carica()) messaggio.setText("Richieste aggiornate. Qui trovi lo stato e la nota del titolare.");
    }

    private boolean carica() {
        try {
            tabella.getItems().setAll(service.mieRichieste(utente));
            return true;
        } catch (SQLException | SecurityException e) {
            tabella.getItems().clear();
            messaggio.setText("Impossibile leggere le richieste. Verifica accesso e database.");
            return false;
        }
    }
}
