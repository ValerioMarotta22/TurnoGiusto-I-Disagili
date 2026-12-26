package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.service.*;
import it.disagili.turnogiusto.service.ApprovazioneScambioService.*;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import java.util.*;
import java.util.function.Consumer;

/** Ogni selettore modifica solo l'incarico del servizio indicato. */
public class DettaglioScambioController {
    @FXML private Label riepilogo, avvisi, errore;
    @FXML private VBox selettori;
    @FXML private CheckBox conferma;
    @FXML private TextArea motivo;
    @FXML private Button approva, rifiuta;
    private final Map<RiferimentoTurno, Integer> scelte = new HashMap<>();
    private Anteprima vista;
    private Utente utente;
    private ApprovazioneScambioService service;
    private Consumer<String> completato;

    void mostra(ApprovazioneScambioService service, Utente utente, Voce voce, Anteprima vista,
                Consumer<String> completato) {
        this.service = service;
        this.utente = utente;
        this.vista = vista;
        this.completato = completato;
        var r = vista.richiesta();
        riepilogo.setText(voce.richiedente() + " offre " + GestioneScambiController.descrivi(r.turnoRichiedente())
                + "\n" + voce.destinatario() + " offre " + GestioneScambiController.descrivi(r.turnoDestinatario())
                + "\n" + Objects.toString(r.motivazione(), ""));
        for (var s : vista.sostituzioni()) {
            selettori.getChildren().add(new Label(GestioneScambiController.descrivi(s.turno())));
            if (s.candidati().isEmpty()) {
                var blocco = new Label("Nessun cameriere full-time idoneo. Scambio non approvabile.");
                blocco.setWrapText(true);
                blocco.setStyle("-fx-text-fill: #a52b23;");
                selettori.getChildren().add(blocco);
                motivo.setText("Il servizio resterebbe senza caposala. Proponi uno scambio con un cameriere full-time disponibile.");
                continue;
            }
            if (s.automatica()) {
                // La nomina diventa effettiva soltanto dopo l'approvazione dello scambio.
                var automatico = new Label("All’approvazione, " + s.candidati().getFirst().nome()
                        + " diventerà caposala. È l’unica persona idonea.");
                automatico.setWrapText(true);
                automatico.setStyle("-fx-text-fill: #185b47; -fx-font-weight: bold;");
                selettori.getChildren().add(automatico);
                continue;
            }
            var elenco = new ComboBox<Candidato>();
            elenco.setMaxWidth(Double.MAX_VALUE);
            elenco.setPromptText("Scegli il nuovo caposala");
            elenco.getItems().setAll(s.candidati());
            elenco.valueProperty().addListener((o, prima, scelta) -> {
                if (scelta == null) scelte.remove(s.turno());
                else scelte.put(s.turno(), scelta.id());
                aggiorna();
            });
            selettori.getChildren().add(elenco);
        }
        avvisi.setText(vista.avvisi().isEmpty() ? "Nessun avviso US07." : String.join("\n", vista.avvisi()));
        conferma.setVisible(!vista.avvisi().isEmpty() && !vista.senzaSostituti());
        conferma.setManaged(conferma.isVisible());
        conferma.selectedProperty().addListener((o, prima, dopo) -> aggiorna());
        rifiuta.disableProperty().bind(motivo.textProperty().map(String::isBlank));
        aggiorna();
    }

    private void aggiorna() {
        boolean sceltaMancante = vista.sostituzioni().stream()
                .anyMatch(s -> !s.automatica() && !scelte.containsKey(s.turno()));
        approva.setDisable(vista.senzaSostituti() || sceltaMancante
                || (!vista.avvisi().isEmpty() && !conferma.isSelected()));
    }

    @FXML private void chiudi() { ((Stage) approva.getScene().getWindow()).close(); }
    @FXML private void approvaScambio() { salva(true); }
    @FXML private void rifiutaScambio() { salva(false); }

    private void salva(boolean accetta) {
        var finestra = (Stage) approva.getScene().getWindow();
        var radice = finestra.getScene().getRoot();
        if (radice.isDisabled()) return;
        var selezione = Map.copyOf(scelte);
        var testo = motivo.getText();
        boolean confermato = conferma.isSelected();
        var task = new Task<Void>() {
            @Override protected Void call() throws Exception {
                if (!Objects.equals(utente, SessioneUtente.corrente().orElse(null))) {
                    throw new SecurityException("Sessione cambiata. Riapri la schermata.");
                }
                if (accetta) service.approva(utente, vista, selezione, confermato);
                else service.rifiuta(utente, vista.richiesta(), testo);
                return null;
            }
        };
        radice.setDisable(true);
        finestra.setOnCloseRequest(e -> e.consume());
        task.setOnSucceeded(e -> {
            finestra.setOnCloseRequest(null);
            chiudi();
            completato.accept(accetta ? "Scambio approvato e piano aggiornato." : "Richiesta rifiutata. Piano invariato.");
        });
        task.setOnFailed(e -> {
            radice.setDisable(false);
            finestra.setOnCloseRequest(null);
            errore.setText(task.getException() instanceof java.sql.SQLException
                    ? "Salvataggio non confermato. Aggiorna l’elenco prima di riprovare."
                    : task.getException().getMessage());
        });
        Thread.startVirtualThread(task);
    }
}
