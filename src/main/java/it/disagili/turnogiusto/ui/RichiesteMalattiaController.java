package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.RichiestaMalattiaRepository.Riepilogo;
import it.disagili.turnogiusto.service.*;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.*;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.Supplier;

/** Storico personale: nessun selettore di dipendente e nessun PDF caricato nell'elenco. */
public class RichiesteMalattiaController {
    @FXML private TableView<Riepilogo> tabella;
    @FXML private TableColumn<Riepilogo, String> titoloColonna, invioColonna, statoColonna;
    @FXML private Button nuova, aggiorna;
    @FXML private Label messaggio;
    private final RichiestaMalattiaService service;
    private final Supplier<Utente> sessione;
    private boolean caricamento;

    public RichiesteMalattiaController() {
        this(new RichiestaMalattiaService(), () -> SessioneUtente.corrente().orElse(null));
    }
    RichiesteMalattiaController(RichiestaMalattiaService service, Supplier<Utente> sessione) {
        this.service = service;
        this.sessione = sessione;
    }

    @FXML private void initialize() {
        // Il clic riguarda solo righe reali, non l'intestazione o lo spazio vuoto.
        tabella.setRowFactory(t -> {
            var riga = new TableRow<Riepilogo>();
            riga.setOnMouseClicked(e -> {
                if (!riga.isEmpty() && e.getButton() == javafx.scene.input.MouseButton.PRIMARY
                        && e.getClickCount() == 1) apriDettaglio(riga.getItem());
            });
            return riga;
        });
        titoloColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().titolo()));
        var formato = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");
        invioColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().dataInvio().format(formato)));
        // Lo stato e quello dell ultimo documento inviato: il dettaglio li mostra tutti.
        statoColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(StatoCertificatoTesto.di(c.getValue().stato())));
        tabella.setPlaceholder(new Label("Nessuna richiesta da mostrare."));
        onAggiorna();
    }

    @FXML private void onAggiorna() {
        if (caricamento) return;
        var utente = sessione.get();
        tabella.getItems().clear();
        try { service.verificaDipendente(utente); }
        catch (IllegalArgumentException e) {
            nuova.setDisable(true);
            messaggio.setText(e.getMessage());
            return;
        }
        caricamento = true;
        nuova.setDisable(true);
        aggiorna.setDisable(true);
        messaggio.setText("Caricamento delle richieste…");
        var lavoro = new Task<List<Riepilogo>>() {
            @Override protected List<Riepilogo> call() throws Exception { return service.elencaRichieste(utente); }
        };
        lavoro.setOnSucceeded(e -> {
            terminaCaricamento();
            // Una risposta di una sessione precedente non deve diventare visibile dopo un cambio utente.
            if (!java.util.Objects.equals(utente, sessione.get())) { onAggiorna(); return; }
            tabella.getItems().setAll(lavoro.getValue());
            messaggio.setText(lavoro.getValue().isEmpty() ? "Non hai ancora inviato richieste."
                    : "Richieste inviate: " + lavoro.getValue().size());
        });
        lavoro.setOnFailed(e -> {
            terminaCaricamento();
            messaggio.setText("Impossibile caricare le richieste. Premi Aggiorna per riprovare.");
        });
        var thread = new Thread(lavoro, "elenco-richieste-malattia");
        thread.setDaemon(true);
        thread.start();
    }

    private void terminaCaricamento() {
        caricamento = false;
        aggiorna.setDisable(false);
        nuova.setDisable(false);
    }

    private void apriDettaglio(Riepilogo riepilogo) {
        try {
            service.verificaDipendente(sessione.get());
            var loader = new FXMLLoader(getClass().getResource("dettaglio-richiesta-malattia-view.fxml"));
            loader.setControllerFactory(t -> new DettaglioRichiestaMalattiaController(service, sessione, riepilogo.id()));
            Parent vista = loader.load();
            var finestra = new Stage();
            finestra.setTitle("Dettaglio richiesta n. " + riepilogo.id());
            finestra.initOwner(tabella.getScene().getWindow());
            finestra.initModality(Modality.WINDOW_MODAL);
            finestra.setScene(new Scene(vista));
            finestra.setOnHidden(e -> onAggiorna());
            finestra.show();
        } catch (Exception e) { messaggio.setText("Impossibile aprire il dettaglio della richiesta."); }
    }

    @FXML private void onNuova() {
        try {
            service.verificaDipendente(sessione.get());
            var loader = new FXMLLoader(getClass().getResource("richiesta-malattia-form.fxml"));
            var controller = new RichiestaMalattiaFormController(service, sessione);
            loader.setControllerFactory(t -> controller);
            Parent contenuto = loader.load();
            var finestra = new Stage();
            finestra.setTitle("Invia nuova richiesta");
            finestra.initOwner(nuova.getScene().getWindow());
            finestra.initModality(Modality.WINDOW_MODAL);
            finestra.setScene(new Scene(contenuto));
            controller.setAzioneAnnulla(finestra::close);
            finestra.setOnCloseRequest(e -> { if (controller.invioInCorso()) e.consume(); });
            // Rilettura anche dopo un errore ambiguo, per mostrare quanto risulta davvero salvato.
            finestra.setOnHidden(e -> onAggiorna());
            finestra.show();
        } catch (IllegalArgumentException e) { messaggio.setText(e.getMessage()); }
        catch (java.io.IOException e) { messaggio.setText("Impossibile aprire il modulo di invio."); }
    }
}
