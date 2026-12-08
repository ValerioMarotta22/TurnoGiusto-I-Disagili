package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.RichiestaMalattiaService;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.stage.*;
import java.util.function.Supplier;

/** Dettaglio in sola lettura: i documenti originali non hanno comandi di modifica. */
public class DettaglioRichiestaMalattiaController {
    @FXML private Label titolo, messaggio;
    @FXML private TableView<CertificatoMalattia> documenti;
    @FXML private TableColumn<CertificatoMalattia, String> inizio, fine, nome, stato, nota;
    @FXML private Button prolunga, scarica;
    private final RichiestaMalattiaService service;
    private final Supplier<Utente> sessione;
    private final int id;
    private RichiestaMalattia richiesta;

    /** Chiude solo il dettaglio: l'elenco sottostante rimane aperto e si aggiorna. */
    @FXML private void onIndietro() {
        if (titolo.getScene() != null && titolo.getScene().getWindow() instanceof Stage finestra) {
            finestra.close();
        }
    }

    DettaglioRichiestaMalattiaController(RichiestaMalattiaService service, Supplier<Utente> sessione, int id) {
        this.service = service; this.sessione = sessione; this.id = id;
    }
    @FXML private void initialize() {
        var formato = java.time.format.DateTimeFormatter.ofPattern("dd/MM/uuuu");
        inizio.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().dataInizio().format(formato)));
        fine.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().dataFine().format(formato)));
        nome.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().nomeFile()));
        stato.setCellValueFactory(c -> new ReadOnlyStringWrapper(StatoCertificatoTesto.di(c.getValue().stato())));
        // US15: se il titolare ha rifiutato si legge il suo motivo, altrimenti l eventuale nota del caposala.
        nota.setCellValueFactory(c -> {
            var documento = c.getValue();
            String testo = documento.motivoRifiuto() != null ? documento.motivoRifiuto() : documento.notaCaposala();
            return new ReadOnlyStringWrapper(testo == null ? "" : testo);
        });
        documenti.setEditable(false);
        scarica.disableProperty().bind(documenti.getSelectionModel().selectedItemProperty().isNull());
        carica();
    }
    private void carica() {
        documenti.getItems().clear();
        richiesta = null;
        prolunga.setDisable(true);
        var utente = sessione.get();
        var lavoro = new Task<RichiestaMalattia>() {
            @Override protected RichiestaMalattia call() throws Exception { return service.dettaglio(utente, id); }
        };
        messaggio.setText("Caricamento…");
        lavoro.setOnSucceeded(e -> {
            if (!java.util.Objects.equals(utente, sessione.get())) { messaggio.setText("Accesso cambiato. Riapri la richiesta."); return; }
            richiesta = lavoro.getValue();
            titolo.setText(richiesta.titolo());
            documenti.getItems().setAll(richiesta.certificati());
            prolunga.setDisable(!service.prorogaDisponibile(richiesta));
            messaggio.setText(prolunga.isDisabled()
                    ? "Sola lettura. Proroga disponibile il giorno della scadenza e quello successivo."
                    : "Sola lettura. Puoi inviare una proroga con un nuovo certificato.");
        });
        lavoro.setOnFailed(e -> messaggio.setText("Impossibile leggere la richiesta. Chiudi e riprova."));
        avvia(lavoro);
    }

    @FXML private void onProlunga() {
        if (richiesta == null) return;
        try {
            service.verificaProprietario(sessione.get(), richiesta);
            if (!service.prorogaDisponibile(richiesta)) { carica(); return; }
            var loader = new FXMLLoader(getClass().getResource("richiesta-malattia-form.fxml"));
            var controller = new RichiestaMalattiaFormController(service, sessione);
            loader.setControllerFactory(t -> controller);
            Parent vista = loader.load();
            controller.configuraProroga(id, richiesta);
            // Il titolo distingue chiaramente la proroga da un nuovo invio iniziale.
            ((Label) loader.getNamespace().get("intestazione")).setText("Invia proroga");
            var finestra = new Stage();
            finestra.setTitle("Prolunga richiesta");
            finestra.initOwner(prolunga.getScene().getWindow());
            finestra.initModality(Modality.WINDOW_MODAL);
            finestra.setScene(new Scene(vista));
            controller.setAzioneAnnulla(finestra::close);
            finestra.setOnCloseRequest(e -> { if (controller.invioInCorso()) e.consume(); });
            finestra.setOnHidden(e -> carica());
            finestra.show();
        } catch (Exception e) { messaggio.setText("Impossibile aprire la proroga. Riapri la richiesta."); }
    }

    @FXML private void onScarica() {
        var scelto = documenti.getSelectionModel().getSelectedItem();
        if (scelto == null || richiesta == null) return;
        try { service.verificaProprietario(sessione.get(), richiesta); }
        catch (IllegalArgumentException e) { messaggio.setText(e.getMessage()); return; }
        var chooser = new FileChooser();
        chooser.setTitle("Salva copia del certificato");
        // Nome locale controllato, senza usare il nome del documento come percorso.
        chooser.setInitialFileName("certificato-" + id + ".pdf");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        var destinazione = chooser.showSaveDialog(scarica.getScene().getWindow());
        if (destinazione == null) return;
        var lavoro = new Task<Void>() {
            @Override protected Void call() throws Exception {
                java.nio.file.Files.write(destinazione.toPath(), scelto.contenutoPdf()); return null;
            }
        };
        lavoro.setOnSucceeded(e -> messaggio.setText("Copia PDF salvata: puoi aprirla dal tuo computer."));
        lavoro.setOnFailed(e -> messaggio.setText("Impossibile salvare la copia del PDF."));
        avvia(lavoro);
    }

    private void avvia(Task<?> lavoro) {
        var thread = new Thread(lavoro, "dettaglio-certificato"); thread.setDaemon(true); thread.start();
    }
}
