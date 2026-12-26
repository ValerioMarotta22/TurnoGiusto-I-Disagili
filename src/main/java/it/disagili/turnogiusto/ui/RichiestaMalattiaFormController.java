package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.CertificatoMalattia;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.RichiestaMalattiaService;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Supplier;

/** Modulo di invio iniziale. Il service decide le regole e salva; qui gestiamo l'interazione. */
public class RichiestaMalattiaFormController {
    @FXML private TextField titolo;
    @FXML private DatePicker dataInizio, dataFine;
    @FXML private Label documento, messaggio;
    @FXML private Button allega, invia, annulla;
    private final RichiestaMalattiaService service;
    private final Supplier<Utente> sessione;
    private Path pdf;
    private Integer richiestaDaProlungare;

    /** Chiamato dopo il caricamento FXML: titolo e inizio derivano dallo storico. */
    void configuraProroga(int id, it.disagili.turnogiusto.model.RichiestaMalattia richiesta) {
        richiestaDaProlungare = id;
        titolo.setText(richiesta.titolo());
        titolo.setEditable(false);
        dataInizio.setValue(richiesta.certificati().stream().map(CertificatoMalattia::dataFine)
                .max(java.time.LocalDate::compareTo).orElseThrow().plusDays(1));
        dataInizio.setDisable(true);
        invia.setText("Invia proroga");
    }
    private boolean occupato, completato;
    private Runnable azioneAnnulla = () -> {};

    public RichiestaMalattiaFormController() {
        this(new RichiestaMalattiaService(), () -> SessioneUtente.corrente().orElse(null));
    }

    // Test: service simulato e identita controllata, nessun MySQL.
    RichiestaMalattiaFormController(RichiestaMalattiaService service, Supplier<Utente> sessione) {
        this.service = Objects.requireNonNull(service);
        this.sessione = Objects.requireNonNull(sessione);
    }

    /** Il contenitore potra tornare all'elenco senza chiudere l'intera applicazione. */
    public void setAzioneAnnulla(Runnable azione) { azioneAnnulla = Objects.requireNonNull(azione); }

    /** Il contenitore impedisce la chiusura del modulo durante il salvataggio. */
    public boolean invioInCorso() { return occupato; }

    @FXML private void initialize() {
        // Date non editabili a mano: evita discrepanze tra testo e valore del DatePicker.
        dataInizio.setEditable(false);
        dataInizio.setDayCellFactory(calendario -> new DateCell() {
            @Override public void updateItem(java.time.LocalDate giorno, boolean vuota) {
                super.updateItem(giorno, vuota);
                setDisable(vuota || giorno == null || !service.inizioConsentito(giorno));
            }
        });
        dataFine.setEditable(false);
    }

    @FXML private void onAllega() {
        var scelta = new FileChooser();
        scelta.setTitle("Seleziona il certificato PDF");
        scelta.getExtensionFilters().add(new FileChooser.ExtensionFilter("Documenti PDF", "*.pdf", "*.PDF"));
        var file = scelta.showOpenDialog(allega.getScene().getWindow());
        if (file != null) selezionaDocumento(file.toPath());
    }

    // Punto condiviso da selettore e test: conserva solo il percorso fino all'invio.
    void selezionaDocumento(Path percorso) {
        if (occupato || completato) return;
        pdf = percorso;
        documento.setText(percorso == null ? "Nessun PDF selezionato" : percorso.getFileName().toString());
    }

    @FXML private void onInvia() {
        if (occupato || completato) return;
        Utente utente = sessione.get();
        try {
            service.verificaDipendente(utente);
            if (titolo.getText().isBlank()) throw new IllegalArgumentException("Inserisci un titolo per la richiesta.");
            if (dataInizio.getValue() == null || dataFine.getValue() == null)
                throw new IllegalArgumentException("Seleziona la data di inizio e di fine.");
            if (pdf == null) throw new IllegalArgumentException("Allega il certificato PDF.");
        } catch (IllegalArgumentException errore) {
            messaggio.setText(errore.getMessage());
            return;
        }
        // Copia dei valori sul thread grafico: il lavoro in background non legge i controlli.
        String testo = titolo.getText();
        var inizio = dataInizio.getValue();
        var fine = dataFine.getValue();
        Path percorso = pdf;
        occupato = true;
        aggiornaControlli();
        messaggio.setText("Invio in corso…");
        var lavoro = new Task<Integer>() {
            @Override protected Integer call() throws Exception {
                byte[] contenuto;
                // Lettura limitata: non carichiamo in memoria un file arbitrariamente grande.
                try (var stream = Files.newInputStream(percorso)) {
                    contenuto = stream.readNBytes(5 * 1024 * 1024 + 1);
                }
                if (contenuto.length > 5 * 1024 * 1024)
                    throw new IllegalArgumentException("Il PDF non può superare 5 MiB.");
                var certificato = new CertificatoMalattia(inizio, fine, percorso.getFileName().toString(), contenuto);
                return richiestaDaProlungare == null ? service.inviaRichiesta(utente, testo, certificato)
                        : service.inviaProroga(utente, richiestaDaProlungare, certificato);
            }
        };
        lavoro.setOnSucceeded(e -> {
            occupato = false;
            completato = true; // Impedisce di inviare nuovamente lo stesso modulo.
            aggiornaControlli();
            annulla.setText("Chiudi");
            messaggio.setText(richiestaDaProlungare == null
                    ? "Richiesta inviata correttamente." : "Proroga inviata correttamente.");
        });
        lavoro.setOnFailed(e -> {
            occupato = false;
            aggiornaControlli(); // I campi e il PDF selezionato restano disponibili per riprovare.
            Throwable errore = lavoro.getException();
            messaggio.setText(errore instanceof IllegalArgumentException ? errore.getMessage()
                    : errore instanceof java.io.IOException ? "Impossibile leggere il PDF. Seleziona un file accessibile."
                    : "Invio non confermato. Verifica le richieste salvate prima di riprovare.");
        });
        var thread = new Thread(lavoro, "invio-certificato");
        thread.setDaemon(true);
        thread.start();
    }

    private void aggiornaControlli() {
        boolean blocco = occupato || completato;
        titolo.setDisable(blocco);
        dataInizio.setDisable(blocco || richiestaDaProlungare != null);
        dataFine.setDisable(blocco);
        allega.setDisable(blocco);
        invia.setDisable(blocco);
        annulla.setDisable(occupato);
    }

    @FXML private void onAnnulla() {
        if (!occupato) azioneAnnulla.run();
    }
}
