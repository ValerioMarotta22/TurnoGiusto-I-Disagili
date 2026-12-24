package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.service.ApprovazioneScambioService;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.*;

/** US12. Ogni istanza appartiene a un solo accesso verificato dalla schermata US23. */
public class ScambiCaposalaController {
    @FXML private VBox elenco;
    @FXML private ScrollPane dettaglio;
    @FXML private TableView<Voce> richieste;
    @FXML private TableColumn<Voce, String> primo, secondo, offerto, ricevuto;
    @FXML private Button valuta;
    @FXML private Label stato, cambi, motivo, vincoli;
    @FXML private CheckBox conferma;
    @FXML private TextArea ragione;

    private final ApprovazioneScambioService service;
    private Executor esecutore;
    private BooleanSupplier attivo;
    private Runnable aggiornaColleghi;
    private Utente utente;
    private String codice;
    private Valutazione corrente;
    private boolean occupato;

    public ScambiCaposalaController() { this(new ApprovazioneScambioService()); }

    ScambiCaposalaController(ApprovazioneScambioService service) { this.service = service; }

    @FXML private void initialize() {
        primo.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().richiedente()));
        secondo.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().destinatario()));
        offerto.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                GestioneScambiController.descrivi(c.getValue().richiesta().turnoRichiedente())));
        ricevuto.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                GestioneScambiController.descrivi(c.getValue().richiesta().turnoDestinatario())));
        valuta.disableProperty().bind(richieste.getSelectionModel().selectedItemProperty().isNull());
    }

    void avvia(Supplier<Utente> sessione, AccessoServizioCaposala accesso, Executor esecutore,
               BooleanSupplier stessoServizio, Runnable aggiornaColleghi) {
        this.esecutore = esecutore;
        this.aggiornaColleghi = aggiornaColleghi;
        utente = sessione.get();
        codice = accesso.codice();
        attivo = () -> stessoServizio.getAsBoolean() && utente != null
                && Objects.equals(utente.dipendenteId(), accesso.dipendenteId())
                && Objects.equals(utente, sessione.get());
        ricarica();
    }

    @FXML private void ricarica() { carica(""); }

    private void carica(String esito) {
        torna();
        richieste.getItems().clear();
        esegui(() -> service.inAttesaCaposala(utente, codice), lista -> {
            richieste.getItems().setAll(lista);
            stato.setText(esito.isEmpty() ? "Scambi accettati dal collega in attesa della tua decisione." : esito);
        }, esito);
    }

    @FXML private void torna() {
        corrente = null;
        ragione.clear();
        conferma.setSelected(false);
        stato.setText("");
        dettaglio.setVisible(false);
        dettaglio.setManaged(false);
        elenco.setVisible(true);
        elenco.setManaged(true);
    }

    // Mantiene la conferma legata proprio alla simulazione mostrata, senza
    // consentire alla vista di costruire o modificare il piano da salvare.
    @FunctionalInterface interface Approvazione { void salva(boolean conferma) throws SQLException; }
    record Valutazione(RichiestaScambio richiesta, List<String> avvisi, Approvazione approvazione) {}

    Valutazione prepara(int id) throws SQLException {
        var vista = service.apriCaposala(utente, codice, id);
        return new Valutazione(vista.richiesta(), vista.avvisi(),
                ok -> service.approvaCaposala(utente, codice, vista, ok));
    }

    @FXML private void apri() {
        var voce = richieste.getSelectionModel().getSelectedItem();
        if (voce == null) return;
        var richiesta = voce.richiesta();
        esegui(() -> prepara(richiesta.id()), vista -> {
            if (!richiesta.equals(vista.richiesta())) {
                stato.setText("La richiesta è cambiata. Aggiorna l’elenco.");
                return;
            }
            corrente = vista;
            elenco.setVisible(false);
            elenco.setManaged(false);
            dettaglio.setManaged(true);
            dettaglio.setVisible(true);
            dettaglio.setVvalue(0);
            stato.setText("Scambio n. " + richiesta.id() + " · Il piano verrà aggiornato solo dopo l’approvazione.");
            cambi.setText(riga(richiesta.turnoRichiedente(), voce.richiedente(), voce.destinatario())
                    + "\n" + riga(richiesta.turnoDestinatario(), voce.destinatario(), voce.richiedente()));
            motivo.setText("Motivo della richiesta · " + Objects.requireNonNullElse(richiesta.motivazione(), "Non indicato"));
            boolean avvisi = !vista.avvisi().isEmpty();
            vincoli.setText(avvisi ? "Avvisi sul piano dopo lo scambio\n• " + String.join("\n• ", vista.avvisi())
                    : "Nessuna violazione rilevata.");
            vincoli.getStyleClass().setAll("label", "stato", avvisi ? "errore" : "nota");
            conferma.setManaged(avvisi);
            conferma.setVisible(avvisi);
        }, "");
    }

    private static String riga(RiferimentoTurno turno, String prima, String dopo) {
        return GestioneScambiController.descrivi(turno) + " · " + turno.ruolo() + " · " + prima + " → " + dopo;
    }

    @FXML private void approva() {
        if (corrente == null) return;
        boolean ok = conferma.isSelected();
        if (!corrente.avvisi().isEmpty() && !ok) {
            stato.setText("Per approvare comunque, conferma di aver letto gli avvisi.");
            conferma.requestFocus();
            return;
        }
        var vista = corrente;
        esegui(() -> {
            vista.approvazione().salva(ok);
            return "Scambio approvato. Entrambi i turni sono stati aggiornati.";
        }, esito -> {
            carica(esito);
            aggiornaColleghi.run();
        }, "");
    }

    @FXML private void rifiuta() {
        if (corrente == null) return;
        String testo = ragione.getText().strip();
        if (testo.isBlank()) {
            stato.setText("Scrivi il motivo del rifiuto.");
            ragione.requestFocus();
            return;
        }
        var richiesta = corrente.richiesta();
        esegui(() -> {
            service.rifiutaCaposala(utente, codice, richiesta, testo);
            return "Scambio rifiutato. Il piano è rimasto invariato.";
        }, this::carica, "");
    }

    // Una sola operazione JDBC alla volta. Un esito già salvato resta visibile
    // anche se la successiva rilettura dell'elenco non riesce.
    private <T> void esegui(Callable<T> azione, Consumer<T> mostra, String esito) {
        if (occupato || !verificaSessione()) return;
        blocca(true);
        stato.setText(esito + " Operazione in corso…");
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return azione.call(); }
        };
        task.setOnSucceeded(e -> {
            blocca(false);
            if (verificaSessione()) mostra.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            blocca(false);
            if (!verificaSessione()) return;
            var causa = task.getException();
            if (causa instanceof SecurityException) {
                torna();
                richieste.getItems().clear();
            }
            stato.setText(esito + " " + (causa instanceof IllegalArgumentException
                    || causa instanceof IllegalStateException || causa instanceof SecurityException
                    ? causa.getMessage() : "Operazione non confermata. Aggiorna l’elenco prima di riprovare."));
        });
        try {
            esecutore.execute(task);
        } catch (RuntimeException errore) {
            blocca(false);
            stato.setText(esito + " Impossibile avviare l’operazione. Riprova.");
        }
    }

    private boolean verificaSessione() {
        if (attivo.getAsBoolean()) return true;
        torna();
        richieste.getItems().clear();
        stato.setText("Accedi nuovamente al servizio.");
        return false;
    }

    private void blocca(boolean valore) {
        occupato = valore;
        elenco.setDisable(valore);
        dettaglio.setDisable(valore);
    }
}
