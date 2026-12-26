package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.StatoCertificato;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.ValidazioneCertificatiRepository.Voce;
import it.disagili.turnogiusto.service.Autorizzazioni;
import it.disagili.turnogiusto.service.Funzione;
import it.disagili.turnogiusto.service.SessioneUtente;
import it.disagili.turnogiusto.service.ValidazioneCertificatiService;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.stage.FileChooser;

import java.io.IOException;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;

/** US15: il titolare vede i certificati arrivati, ne salva una copia e li valida o rifiuta. */
public class ValidazioneCertificatiController {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    @FXML private TableView<Voce> tabella;
    @FXML private TableColumn<Voce, String> dipendenteColonna, dalColonna, alColonna, documentoColonna,
            controlloColonna, notaColonna, statoColonna;
    @FXML private TextArea motivo, commenti;
    @FXML private Button aggiorna, scarica, valida, rifiuta;
    @FXML private Label messaggio;

    private final ValidazioneCertificatiService servizio;
    private final Utente utente;

    public ValidazioneCertificatiController() {
        this(new ValidazioneCertificatiService(), SessioneUtente.corrente().orElse(null));
    }

    // Per i test: service finto e utente scelto.
    ValidazioneCertificatiController(ValidazioneCertificatiService servizio, Utente utente) {
        this.servizio = servizio;
        this.utente = utente;
    }

    @FXML
    private void initialize() {
        colonna(dipendenteColonna, Voce::nomeDipendente);
        colonna(dalColonna, v -> v.dataInizio().format(DATA));
        colonna(alColonna, v -> v.dataFine().format(DATA));
        colonna(documentoColonna, Voce::nomeFile);
        colonna(controlloColonna, v -> v.controllatoDa() == null
                ? "Nessun controllo del caposala" : "Controllato da " + v.controllatoDa());
        colonna(notaColonna, v -> v.notaCaposala() == null ? "" : v.notaCaposala().replace("\n", "  |  "));
        colonna(statoColonna, v -> {
            if (servizio.scaduto(v)) return "Scaduto";
            return v.stato() == StatoCertificato.INVIATO ? "Da validare" : StatoCertificatoTesto.di(v.stato());
        });
        tabella.getSelectionModel().selectedItemProperty().addListener((o, prima, scelta) -> {
            motivo.setText(scelta == null || scelta.motivoRifiuto() == null ? "" : scelta.motivoRifiuto());
            commenti.setText(scelta == null || scelta.notaCaposala() == null ? "" : scelta.notaCaposala());
            aggiornaPulsanti();
        });
        aggiornaPulsanti();
        if (Autorizzazioni.consentita(utente, Funzione.VALIDA_CERTIFICATI)) {
            onAggiorna();
        } else {
            aggiorna.setDisable(true);
            messaggio.setText("Questa pagina è riservata al titolare.");
        }
    }

    private static void colonna(TableColumn<Voce, String> colonna, Function<Voce, String> testo) {
        colonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(testo.apply(c.getValue())));
    }

    private void aggiornaPulsanti() {
        Voce scelta = tabella.getSelectionModel().getSelectedItem();
        boolean daValidare = scelta != null && scelta.stato() == StatoCertificato.INVIATO && !servizio.scaduto(scelta);
        scarica.setDisable(scelta == null);
        valida.setDisable(!daValidare);
        rifiuta.setDisable(!daValidare);
        motivo.setDisable(!daValidare);
    }

    @FXML
    private void onAggiorna() {
        if (carica()) {
            messaggio.setText(tabella.getItems().isEmpty() ? ""
                    : "Seleziona un certificato. I documenti scaduti sono disponibili in sola lettura.");
        }
    }

    @FXML
    private void onValida() {
        Voce scelta = tabella.getSelectionModel().getSelectedItem();
        if (scelta == null) return;
        esegui(() -> servizio.valida(utente, scelta.id()),
                "Certificato di " + scelta.nomeDipendente() + " validato: risulta assente dal "
                        + scelta.dataInizio().format(DATA) + " al " + scelta.dataFine().format(DATA)
                        + ". I piani già salvati restano da verificare.");
    }

    @FXML
    private void onRifiuta() {
        Voce scelta = tabella.getSelectionModel().getSelectedItem();
        if (scelta == null) return;
        esegui(() -> servizio.rifiuta(utente, scelta.id(), motivo.getText()),
                "Certificato di " + scelta.nomeDipendente() + " rifiutato: il dipendente vede il motivo.");
    }

    @FXML
    private void onScarica() {
        Voce scelta = tabella.getSelectionModel().getSelectedItem();
        if (scelta == null) return;
        var scelta_file = new FileChooser();
        scelta_file.setTitle("Salva copia del certificato");
        // Nome locale controllato: il nome del documento inviato non diventa un percorso.
        scelta_file.setInitialFileName("certificato-" + scelta.id() + ".pdf");
        scelta_file.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        var destinazione = scelta_file.showSaveDialog(scarica.getScene().getWindow());
        if (destinazione == null) return;
        try {
            Files.write(destinazione.toPath(), servizio.documento(utente, scelta.id()).contenutoPdf());
            messaggio.setText("Copia salvata: puoi aprirla dal tuo computer.");
        } catch (SQLException | IOException | IllegalArgumentException | SecurityException e) {
            messaggio.setText("Impossibile salvare la copia del documento.");
        }
    }

    private interface Operazione {
        void esegui() throws SQLException;
    }

    private void esegui(Operazione operazione, String riuscita) {
        try {
            operazione.esegui();
            boolean aggiornato = carica();
            messaggio.setText(riuscita + (aggiornato ? "" : " Elenco non aggiornato: premi Aggiorna."));
        } catch (IllegalArgumentException | IllegalStateException | SecurityException e) {
            tabella.refresh();
            aggiornaPulsanti();
            messaggio.setText(e.getMessage());
        } catch (SQLException e) {
            messaggio.setText("Valutazione non riuscita. Controlla il collegamento al database e aggiorna l'elenco.");
        }
    }

    private boolean carica() {
        try {
            tabella.getItems().setAll(servizio.elenco(utente));
            tabella.getSelectionModel().clearSelection();
            aggiornaPulsanti();
            return true;
        } catch (SQLException | SecurityException e) {
            tabella.getItems().clear();
            aggiornaPulsanti();
            messaggio.setText("Impossibile leggere i certificati. Controlla che il database sia acceso e aggiornato.");
            return false;
        }
    }
}
