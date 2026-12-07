package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import javafx.fxml.FXML;
import javafx.event.ActionEvent;
import javafx.scene.control.*;
import java.sql.SQLException;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.util.function.BooleanSupplier;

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
    @FXML private Button modifica;
    @FXML private Button elimina;
    @FXML private Button annullaModifica;
    @FXML private Label statoModulo;
    @FXML private TableView<RichiestaAssenza> tabella;
    @FXML private Label messaggio;
    private final RichiestaAssenzaService service;
    private final Utente utente;
    private RichiestaAssenza inModifica;
    private BooleanSupplier confermaEliminazione = this::chiediConfermaEliminazione;

    public RichiesteAssenzaController() {
        this(new RichiestaAssenzaService(), SessioneUtente.corrente().orElse(null));
    }

    RichiesteAssenzaController(RichiestaAssenzaService service, Utente utente) {
        this.service = service;
        this.utente = utente;
    }

    void impostaConfermaEliminazione(BooleanSupplier conferma) { this.confermaEliminazione = conferma; }

    @FXML private void initialize() {
        TabellaRichiesteAssenza.configura(tabella, false);
        tabella.getSelectionModel().selectedItemProperty().addListener((o, prima, dopo) -> aggiornaAzioni());
        tipo.getItems().setAll(TipoAssenza.FERIE, TipoAssenza.PERMESSO);
        tipo.setValue(TipoAssenza.FERIE);
        oraInizio.disableProperty().bind(tipo.valueProperty().isNotEqualTo(TipoAssenza.PERMESSO));
        oraFine.disableProperty().bind(tipo.valueProperty().isNotEqualTo(TipoAssenza.PERMESSO));
        dal.valueProperty().addListener((o, prima, dopo) -> suggerisciFine());
        tipo.valueProperty().addListener((o, prima, dopo) -> suggerisciFine());
        impostaDateIniziali();
        boolean consentita = Autorizzazioni.consentita(utente, Funzione.LE_MIE_RICHIESTE);
        invia.setDisable(!consentita);
        aggiorna.setDisable(!consentita);
        aggiornaAzioni();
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
            int id;
            String esito;
            if (inModifica == null) {
                id = service.invia(utente, tipo.getValue(), inizio, fine, motivo.getText());
                esito = " inviata, in attesa di valutazione.";
            } else {
                id = inModifica.id();
                service.modifica(utente, id, inizio, fine, motivo.getText());
                esito = inModifica.stato() == StatoRichiestaAssenza.RIFIUTATA
                        ? " reinviata, tornata in attesa di valutazione."
                        : " modificata, ancora in attesa di valutazione.";
            }
            onAnnullaModifica();
            boolean aggiornato = carica();
            messaggio.setText("Richiesta #" + id + esito
                    + (aggiornato ? "" : " Elenco non aggiornato: premi Aggiorna."));
        } catch (DateTimeParseException e) {
            messaggio.setText("Indica gli orari nel formato HH:mm, per esempio 09:30.");
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            messaggio.setText(e.getMessage());
        } catch (SQLException e) {
            messaggio.setText("Salvataggio non riuscito. Controlla il collegamento al database.");
        }
    }

    @FXML private void onModifica() {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        if (!modificabile(scelta) || inModifica != null) return;
        inModifica = scelta;
        tipo.setValue(scelta.tipo());
        dal.setValue(scelta.inizio().toLocalDate());
        al.setValue(scelta.tipo() == TipoAssenza.FERIE
                ? scelta.fine().minusDays(1).toLocalDate() : scelta.fine().toLocalDate());
        oraInizio.setText(scelta.inizio().format(DateTimeFormatter.ofPattern("HH:mm")));
        oraFine.setText(scelta.fine().format(DateTimeFormatter.ofPattern("HH:mm")));
        motivo.setText(scelta.motivo());
        statoModulo.setText("Modifica richiesta #" + scelta.id() + ": aggiorna descrizione e periodo.");
        invia.setText(scelta.stato() == StatoRichiestaAssenza.RIFIUTATA ? "Reinvia richiesta" : "Salva modifiche");
        aggiornaAzioni();
    }

    @FXML private void onAnnullaModifica() {
        inModifica = null;
        statoModulo.setText("Nuova richiesta");
        invia.setText("Invia richiesta");
        tipo.setValue(TipoAssenza.FERIE);
        impostaDateIniziali();
        oraInizio.setText("09:00");
        oraFine.setText("10:00");
        motivo.clear();
        aggiornaAzioni();
    }

    private void impostaDateIniziali() {
        dal.setValue(LocalDate.now());
        // Serve anche quando Dal e gia oggi e quindi il listener non scatta.
        suggerisciFine();
    }

    /** Propone le date solo per nuove richieste; in modifica conserva il periodo salvato. */
    private void suggerisciFine() {
        if (inModifica != null || dal.getValue() == null) return;
        if (tipo.getValue() == TipoAssenza.FERIE) al.setValue(dal.getValue().plusDays(1));
        else if (tipo.getValue() == TipoAssenza.PERMESSO) al.setValue(dal.getValue());
        // Al resta selezionabile liberamente, anche per ferie di un solo giorno.
    }

    @FXML private void onElimina() {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        if (!modificabile(scelta) || inModifica != null || !confermaEliminazione.getAsBoolean()) return;
        try {
            service.elimina(utente, scelta.id());
            boolean aggiornato = carica();
            messaggio.setText("Richiesta #" + scelta.id() + " eliminata."
                    + (aggiornato ? "" : " Elenco non aggiornato: premi Aggiorna."));
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            carica();
            messaggio.setText(e.getMessage());
        } catch (SQLException e) {
            messaggio.setText("Eliminazione non riuscita. Controlla il collegamento al database.");
        }
    }

    private boolean modificabile(RichiestaAssenza richiesta) {
        return Autorizzazioni.consentita(utente, Funzione.LE_MIE_RICHIESTE)
                && richiesta != null && richiesta.dipendenteId() == utente.dipendenteId()
                && richiesta.stato() != StatoRichiestaAssenza.APPROVATA;
    }

    private void aggiornaAzioni() {
        boolean selezionata = modificabile(tabella.getSelectionModel().getSelectedItem());
        modifica.setDisable(!selezionata || inModifica != null);
        elimina.setDisable(!selezionata || inModifica != null);
        annullaModifica.setDisable(inModifica == null);
        tipo.setDisable(inModifica != null);
    }

    private boolean chiediConfermaEliminazione() {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        Alert conferma = new Alert(Alert.AlertType.CONFIRMATION,
                "Eliminare la richiesta #" + scelta.id() + "?", ButtonType.OK, ButtonType.CANCEL);
        conferma.setHeaderText("Elimina richiesta " + scelta.stato().toString().toLowerCase(java.util.Locale.ITALIAN));
        return conferma.showAndWait().filter(r -> r == ButtonType.OK).isPresent();
    }

    /** Il suggerimento compila il campo, che resta liberamente modificabile. */
    @FXML private void onMotivoPredefinito(ActionEvent evento) {
        if (evento.getSource() instanceof Button suggerimento) {
            motivo.setText(suggerimento.getText());
        }
    }

    @FXML private void onAggiorna() {
        if (carica()) messaggio.setText("Richieste aggiornate. Qui trovi lo stato e la nota del titolare.");
    }

    private boolean carica() {
        try {
            tabella.getItems().setAll(service.mieRichieste(utente));
            tabella.getSelectionModel().clearSelection();
            aggiornaAzioni();
            return true;
        } catch (SQLException | SecurityException e) {
            tabella.getItems().clear();
            aggiornaAzioni();
            messaggio.setText("Impossibile leggere le richieste. Verifica accesso e database.");
            return false;
        }
    }
}
