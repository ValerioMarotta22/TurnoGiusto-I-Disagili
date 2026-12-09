package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.*;
import it.disagili.turnogiusto.service.GestioneCaposalaService;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import java.nio.file.Files;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Consultazione e commenti facoltativi: nessun comando approva o rifiuta il documento.
 * Non mostra lo stato US15. I commenti precedenti sono di sola lettura.
 * Operazioni JDBC in background, risposte mostrate solo alla sessione che le avvia.
 */
public class ControlloCertificatoController {
    @FXML private Label titolo, periodo, messaggio;
    @FXML private TextArea nuovoCommento;
    @FXML private ListView<Commento> commenti;
    @FXML private Button invia, scarica, aggiorna, indietro;
    private final GestioneCaposalaService gestione;
    private final Supplier<Utente> sessione;
    private final Executor esecutore;
    private final String codice;
    private final int certificato;
    private final Utente proprietario;
    private Dettaglio dettaglio;
    private boolean occupato;

    ControlloCertificatoController(GestioneCaposalaService gestione, Supplier<Utente> sessione,
                                  Executor esecutore, String codice, int certificato) {
        this.gestione = gestione;
        this.sessione = sessione;
        this.esecutore = esecutore;
        this.codice = codice;
        this.certificato = certificato;
        this.proprietario = sessione.get();
    }

    @FXML private void initialize() {
        commenti.setPlaceholder(new Label("Nessun commento. Puoi consultare il PDF senza scrivere."));
        var data = DateTimeFormatter.ofPattern("dd/MM/uuuu");
        var ora = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");
        commenti.setCellFactory(lista -> new ListCell<>() {
            @Override protected void updateItem(Commento c, boolean vuota) {
                super.updateItem(c, vuota);
                // Separiamo autore, contesto e testo per rendere leggibili anche note lunghe.
                setText(null);
                setGraphic(null);
                if (vuota || c == null) return;
                var autore = new Label(c.autore());
                autore.getStyleClass().add("autore-commento");
                var contesto = new Label(c.servizio() + " del " + c.giorno().format(data)
                        + " · Inviato il " + c.inviato().format(ora));
                contesto.getStyleClass().add("secondario");
                var testo = new Label(c.testo());
                testo.getStyleClass().add("testo-commento");
                var scheda = new javafx.scene.layout.VBox(5, autore, contesto, testo);
                scheda.prefWidthProperty().bind(lista.widthProperty().subtract(52));
                for (var etichetta : new Label[]{autore, contesto, testo}) {
                    etichetta.setWrapText(true);
                    etichetta.setMaxWidth(Double.MAX_VALUE);
                }
                setGraphic(scheda);
            }
        });
        carica("");
    }

    public boolean inCorso() { return occupato; }

    @FXML private void onAggiorna() { carica(""); }

    private void carica(String prefisso) {
        if (occupato) return;
        dettaglio = null;
        commenti.getItems().clear();
        esegui(() -> gestione.dettaglioCertificato(proprietario, codice, certificato), valore -> {
            dettaglio = valore;
            titolo.setText(valore.riepilogo().dipendente() + " — " + valore.riepilogo().titolo());
            var f = DateTimeFormatter.ofPattern("dd/MM/uuuu");
            periodo.setText(valore.riepilogo().inizio().format(f) + " - " + valore.riepilogo().fine().format(f));
            commenti.getItems().setAll(valore.commenti());
            messaggio.setText(prefisso + (valore.commentabile()
                    ? "Il commento e facoltativo e sara visibile agli altri caposala coinvolti."
                    : "Il documento e consultabile, ma non ammette altri commenti."));
        }, prefisso + "Impossibile leggere il documento. Aggiorna la schermata.");
    }

    @FXML private void onInvia() {
        if (occupato || dettaglio == null || !dettaglio.commentabile()) return;
        String testo = nuovoCommento.getText();
        if (testo == null || testo.isBlank()) {
            messaggio.setText("Scrivi un commento oppure consulta il documento senza inviarne uno.");
            return;
        }
        esegui(() -> {
            gestione.commenta(proprietario, codice, certificato, testo);
            return Boolean.TRUE;
        }, salvato -> {
            // Si svuota solo dopo il commit. Un errore lascia intatto il testo digitato.
            nuovoCommento.clear();
            carica("Commento salvato. ");
        }, "Invio non confermato. Aggiorna e verifica i commenti prima di riprovare.");
    }

    @FXML private void onScarica() {
        if (occupato || dettaglio == null || !sessioneValida()) return;
        var scelta = new FileChooser();
        scelta.setTitle("Salva copia PDF");
        scelta.setInitialFileName("certificato-" + certificato + ".pdf");
        scelta.getExtensionFilters().add(new FileChooser.ExtensionFilter("PDF", "*.pdf"));
        var file = scelta.showSaveDialog(scarica.getScene().getWindow());
        if (file == null) return;
        esegui(() -> {
            // Non usa il PDF memorizzato nella schermata: il codice potrebbe essere scaduto.
            var corrente = gestione.dettaglioCertificato(proprietario, codice, certificato);
            if (!Objects.equals(proprietario, sessione.get())) throw new IllegalArgumentException("Sessione cambiata.");
            Files.write(file.toPath(), corrente.pdf());
            return Boolean.TRUE;
        }, salvato -> messaggio.setText("Copia PDF salvata: puoi aprirla dal tuo computer."),
                "Impossibile salvare la copia del PDF.");
    }

    @FXML private void onIndietro() {
        if (!occupato && indietro.getScene() != null && indietro.getScene().getWindow() instanceof Stage finestra)
            finestra.close();
    }

    /** Un unico avvio impedisce doppi clic e gestisce anche un esecutore non disponibile. */
    private <T> void esegui(Callable<T> azione, Consumer<T> successo, String erroreTecnico) {
        if (occupato || !sessioneValida()) return;
        occupato = true;
        comandi();
        messaggio.setText("Operazione in corso...");
        Task<T> lavoro = new Task<>() { @Override protected T call() throws Exception { return azione.call(); } };
        lavoro.setOnSucceeded(e -> {
            occupato = false;
            if (sessioneValida()) successo.accept(lavoro.getValue());
            comandi();
        });
        lavoro.setOnFailed(e -> {
            occupato = false;
            if (sessioneValida()) messaggio.setText(lavoro.getException() instanceof IllegalArgumentException
                    ? lavoro.getException().getMessage() : erroreTecnico);
            comandi();
        });
        try { esecutore.execute(lavoro); }
        catch (RuntimeException e) {
            occupato = false;
            messaggio.setText("Impossibile avviare l'operazione. Riprova.");
            comandi();
        }
    }

    private boolean sessioneValida() {
        if (proprietario != null && Objects.equals(proprietario, sessione.get())) return true;
        dettaglio = null;
        titolo.setText(""); periodo.setText("");
        commenti.getItems().clear(); nuovoCommento.clear();
        messaggio.setText("Sessione cambiata: chiudi questa finestra.");
        comandi();
        return false;
    }

    private void comandi() {
        boolean valida = proprietario != null && Objects.equals(proprietario, sessione.get());
        invia.setDisable(occupato || !valida || dettaglio == null || !dettaglio.commentabile());
        nuovoCommento.setDisable(invia.isDisabled());
        scarica.setDisable(occupato || !valida || dettaglio == null);
        aggiorna.setDisable(occupato || !valida);
        indietro.setDisable(occupato);
    }
}
