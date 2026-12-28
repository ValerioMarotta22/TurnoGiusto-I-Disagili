package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.service.*;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.*;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.*;

import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Coda del titolare. Gli scambi ordinari non sono decidibili da questa pagina. */
public class GestioneScambiController {
    @FXML private TableView<Voce> tabella;
    @FXML private TableColumn<Voce, String> primo, secondo, da, a;
    @FXML private Button apri;
    @FXML private Label messaggio;
    private final ApprovazioneScambioService service = new ApprovazioneScambioService();
    private final Utente utente = SessioneUtente.corrente().orElse(null);

    static String descrivi(RiferimentoTurno t) {
        return t.servizio() + " · " + t.inizio().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
                + "–" + t.fine().toLocalTime();
    }

    @FXML private void initialize() {
        primo.setCellValueFactory(v -> new ReadOnlyStringWrapper(v.getValue().richiedente()));
        secondo.setCellValueFactory(v -> new ReadOnlyStringWrapper(v.getValue().destinatario()));
        da.setCellValueFactory(v -> new ReadOnlyStringWrapper(descrivi(v.getValue().richiesta().turnoRichiedente())));
        a.setCellValueFactory(v -> new ReadOnlyStringWrapper(descrivi(v.getValue().richiesta().turnoDestinatario())));
        apri.disableProperty().bind(tabella.getSelectionModel().selectedItemProperty().isNull());
        aggiorna();
    }

    private boolean autorizzato() {
        return Autorizzazioni.consentita(utente, Funzione.VALUTA_SCAMBI_CAPOSALA)
                && Objects.equals(utente, SessioneUtente.corrente().orElse(null));
    }

    @FXML void aggiorna() { aggiorna(""); }

    // Il contatore della scheda segue la stessa lista anche dopo una decisione.
    javafx.beans.binding.StringBinding titoloScheda() {
        return javafx.beans.binding.Bindings.size(tabella.getItems()).asString("Scambi da valutare (%d)");
    }

    private void aggiorna(String esito) {
        tabella.getItems().clear();
        if (!autorizzato()) {
            messaggio.setText("Sezione riservata al titolare.");
            return;
        }
        messaggio.setText(esito + " Aggiornamento in corso…");
        esegui(() -> service.inAttesa(utente), voci -> {
            if (autorizzato()) {
                tabella.getItems().setAll(voci);
                messaggio.setText(esito);
            }
        }, esito);
    }

    @FXML private void valuta() {
        var voce = tabella.getSelectionModel().getSelectedItem();
        if (voce == null || !autorizzato()) return;
        esegui(() -> service.apri(utente, voce.richiesta().id()), vista -> {
            if (!autorizzato() || !voce.richiesta().equals(vista.richiesta())) {
                messaggio.setText("Richiesta cambiata. Aggiorna l’elenco.");
                return;
            }
            try {
                var loader = new FXMLLoader(getClass().getResource("dettaglio-scambio-view.fxml"));
                var finestra = new Stage();
                finestra.initOwner(tabella.getScene().getWindow());
                finestra.initModality(Modality.WINDOW_MODAL);
                finestra.setTitle("Scambio n. " + voce.richiesta().id());
                finestra.setScene(new Scene(loader.load()));
                DettaglioScambioController controller = loader.getController();
                controller.mostra(service, utente, voce, vista, this::aggiorna);
                finestra.show();
            } catch (IOException e) {
                messaggio.setText("Impossibile aprire il dettaglio dello scambio.");
            }
        }, "");
    }

    // Le letture JDBC avvengono fuori dal thread JavaFX. Una sola operazione per volta.
    private <T> void esegui(Callable<T> lettura, Consumer<T> mostra, String esito) {
        var pannello = tabella.getParent();
        pannello.setDisable(true);
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return lettura.call(); }
        };
        task.setOnSucceeded(e -> {
            pannello.setDisable(false);
            mostra.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            pannello.setDisable(false);
            var causa = task.getException();
            messaggio.setText(esito + " " + (causa instanceof java.sql.SQLException
                    ? "Lettura non riuscita. Verifica la connessione e la migrazione 16." : causa.getMessage()));
        });
        Thread.startVirtualThread(task);
    }
}
