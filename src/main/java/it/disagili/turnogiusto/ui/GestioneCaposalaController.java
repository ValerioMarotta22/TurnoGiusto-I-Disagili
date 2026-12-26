package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.AccessoServizioCaposala;
import it.disagili.turnogiusto.model.TipoUtente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.GestioneCaposalaService;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Accesso dal menu US23 a un solo servizio e ai certificati che lo riguardano. */
public class GestioneCaposalaController {
    @FXML private TextField codice;
    @FXML private Button accedi;
    @FXML private Button esciServizio;
    @FXML private Label messaggio;
    @FXML private Label servizio;
    @FXML private VBox dettaglio;
    @FXML private javafx.scene.control.TabPane schede;
    @FXML private javafx.scene.control.Tab scambi;
    private ScambiCaposalaController gestioneScambi;

    private final GestioneCaposalaService gestione;
    private final Supplier<Utente> sessione;
    private final Executor esecutore;
    private boolean inCorso;
    @FXML private javafx.scene.control.TableView<it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.Riepilogo> certificati;
    @FXML private javafx.scene.control.TableColumn<it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.Riepilogo, String> nomeDipendente, titoloRichiesta, periodo;
    @FXML private Button apriCertificato;
    @FXML private javafx.scene.control.TableView<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio> colleghi;
    @FXML private javafx.scene.control.TableColumn<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio, String>
            collegaNome, collegaRuolo, collegaOrario;
    private AccessoServizioCaposala accessoCorrente;
    private record Risposta(AccessoServizioCaposala accesso,
            java.util.List<it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.Riepilogo> documenti,
            java.util.List<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio> colleghi) { }

    public GestioneCaposalaController() {
        this(new GestioneCaposalaService(), () -> SessioneUtente.corrente().orElse(null), lavoro -> {
            Thread thread = new Thread(lavoro, "accesso-caposala");
            thread.setDaemon(true);
            thread.start();
        });
    }

    /** Dipendenze sostituibili nei test: FXML reale, senza connessioni reali. */
    GestioneCaposalaController(GestioneCaposalaService gestione, Supplier<Utente> sessione, Executor esecutore) {
        this.gestione = Objects.requireNonNull(gestione);
        this.sessione = Objects.requireNonNull(sessione);
        this.esecutore = Objects.requireNonNull(esecutore);
    }

    @FXML private void initialize() {
        scambi.setOnSelectionChanged(evento -> {
            if (scambi.isSelected() && accessoCorrente != null && gestioneScambi == null) {
                apriScambi();
            }
        });
        collegaNome.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().nome()));
        collegaRuolo.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().ruolo().toString()));
        var ora = DateTimeFormatter.ofPattern("HH:mm");
        collegaOrario.setCellValueFactory(c -> {
            var collega = c.getValue();
            String giornoFine = collega.fine().toLocalDate().equals(collega.inizio().toLocalDate()) ? ""
                    : " del " + collega.fine().format(DateTimeFormatter.ofPattern("dd/MM"));
            return new javafx.beans.property.ReadOnlyStringWrapper(
                    collega.inizio().format(ora) + " - " + collega.fine().format(ora) + giornoFine);
        });
        colleghi.setPlaceholder(new Label("Nessun altro dipendente assegnato a questo servizio."));
        nomeDipendente.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().dipendente()));
        titoloRichiesta.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(c.getValue().titolo()));
        var formato = DateTimeFormatter.ofPattern("dd/MM/uuuu");
        periodo.setCellValueFactory(c -> new javafx.beans.property.ReadOnlyStringWrapper(
                c.getValue().inizio().format(formato) + " - " + c.getValue().fine().format(formato)));
        certificati.setPlaceholder(new Label("Nessun certificato per questo servizio."));
        apriCertificato.disableProperty().bind(certificati.getSelectionModel().selectedItemProperty().isNull());
        certificati.setOnMouseClicked(e -> { if (e.getClickCount() == 2) onApriCertificato(); });
        nascondiServizio();
        aggiornaComandi();
        if (!dipendente(sessione.get())) messaggio.setText("Accedi con il tuo account dipendente.");
    }

    @FXML private void onAccedi() {
        if (inCorso) return; // Protegge anche da due invii ravvicinati con Invio.
        nascondiServizio();
        Utente utente = sessione.get();
        if (!dipendente(utente)) {
            codice.clear();
            messaggio.setText("Accedi con il tuo account dipendente.");
            aggiornaComandi();
            return;
        }
        String inserito = codice.getText();
        if (inserito == null || inserito.isBlank()) {
            messaggio.setText("Inserisci il codice del servizio.");
            return;
        }
        inCorso = true;
        aggiornaComandi();
        messaggio.setText("Verifica del codice in corso…");
        Task<Risposta> lavoro = new Task<>() {
            @Override protected Risposta call() throws Exception {
                var accesso = gestione.accedi(utente, inserito);
                return new Risposta(accesso, gestione.certificati(utente, accesso.codice()),
                        gestione.colleghi(utente, accesso.codice()));
            }
        };
        lavoro.setOnSucceeded(evento -> {
            if (!concludi(utente)) return;
            var accesso = lavoro.getValue().accesso();
            accessoCorrente = accesso;
            certificati.getItems().setAll(lavoro.getValue().documenti());
            colleghi.getItems().setAll(lavoro.getValue().colleghi());
            servizio.setText(accesso.servizio() + " del "
                    + accesso.giorno().format(DateTimeFormatter.ofPattern("dd/MM/uuuu")));
            dettaglio.setVisible(true);
            dettaglio.setManaged(true);
            esciServizio.setDisable(false);
            messaggio.setText("Accesso al servizio verificato.");
            // Il dettaglio dei documenti ripetera la verifica lato service.
            // Questo elenco non costituisce un'autorizzazione permanente.
        });
        lavoro.setOnFailed(evento -> {
            if (!concludi(utente)) return;
            Throwable errore = lavoro.getException();
            messaggio.setText(errore instanceof IllegalArgumentException
                    ? errore.getMessage()
                    : "Impossibile caricare il servizio. Controlla la connessione e lo schema del database e riprova.");
            // Conserviamo il codice per permettere una correzione o un nuovo tentativo.
        });
        try {
            esecutore.execute(lavoro);
        } catch (RuntimeException errore) {
            inCorso = false;
            aggiornaComandi();
            messaggio.setText("Impossibile avviare la verifica. Riprova.");
        }
    }

    /** Una risposta iniziata da un altro account non deve apparire dopo il cambio sessione. */
    private boolean concludi(Utente iniziale) {
        inCorso = false;
        aggiornaComandi();
        if (!Objects.equals(iniziale, sessione.get())) {
            nascondiServizio();
            codice.clear();
            messaggio.setText("La sessione è cambiata. Accedi nuovamente al servizio.");
            return false;
        }
        return true;
    }

    @FXML private void onEsciServizio() {
        if (inCorso) return;
        nascondiServizio();
        codice.clear();
        messaggio.setText("Inserisci un codice per accedere a un servizio.");
        aggiornaComandi();
    }

    private void nascondiServizio() {
        accessoCorrente = null;
        schede.getSelectionModel().selectFirst();
        scambi.setContent(null);
        gestioneScambi = null;
        certificati.getItems().clear();
        colleghi.getItems().clear();
        dettaglio.setVisible(false);
        dettaglio.setManaged(false);
        servizio.setText("");
        esciServizio.setDisable(true);
    }

    // Il codice è quello verificato da US23, anche se il campo di testo è stato modificato.
    private void apriScambi() {
        var accesso = accessoCorrente;
        try {
            var loader = new javafx.fxml.FXMLLoader(getClass().getResource("scambi-caposala-view.fxml"));
            scambi.setContent(loader.load());
            gestioneScambi = loader.getController();
            gestioneScambi.avvia(sessione, accesso, esecutore, () -> accessoCorrente == accesso,
                    () -> aggiornaColleghi(accesso));
        } catch (java.io.IOException errore) {
            scambi.setContent(new Label("Impossibile aprire gli scambi. Riapri la scheda."));
        }
    }

    // Dopo il commit la squadra può essere cambiata. Ignora eventuali risposte
    // tardive se il caposala ha già aperto un altro servizio.
    private void aggiornaColleghi(AccessoServizioCaposala accesso) {
        var utente = sessione.get();
        colleghi.getItems().clear();
        messaggio.setText("Aggiornamento dei colleghi in corso…");
        var lavoro = new Task<java.util.List<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio>>() {
            @Override protected java.util.List<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio> call()
                    throws Exception {
                return gestione.colleghi(utente, accesso.codice());
            }
        };
        lavoro.setOnSucceeded(e -> {
            if (accessoCorrente == accesso && Objects.equals(utente, sessione.get()) && lavoro == ultimoAggiornamento) {
                colleghi.getItems().setAll(lavoro.getValue());
                messaggio.setText("Colleghi aggiornati.");
            }
        });
        lavoro.setOnFailed(e -> {
            if (accessoCorrente == accesso && lavoro == ultimoAggiornamento)
                messaggio.setText("Riapri il servizio per aggiornare i colleghi.");
        });
        ultimoAggiornamento = lavoro;
        esecutore.execute(lavoro);
    }

    private Task<?> ultimoAggiornamento;

    private void aggiornaComandi() {
        boolean bloccato = inCorso || !dipendente(sessione.get());
        codice.setDisable(bloccato);
        accedi.setDisable(bloccato);
        if (inCorso) esciServizio.setDisable(true);
    }

    private static boolean dipendente(Utente utente) {
        return utente != null && utente.tipo() == TipoUtente.DIPENDENTE;
    }

    /** Ogni dettaglio rilegge l'autorizzazione: l'elenco non e un permesso permanente. */
    @FXML private void onApriCertificato() {
        var scelto = certificati.getSelectionModel().getSelectedItem();
        if (inCorso || scelto == null || accessoCorrente == null) return;
        try {
            var loader = new javafx.fxml.FXMLLoader(getClass().getResource("controllo-certificato-view.fxml"));
            var controller = new ControlloCertificatoController(gestione, sessione, esecutore,
                    accessoCorrente.codice(), scelto.id());
            loader.setControllerFactory(t -> controller);
            javafx.scene.Parent vista = loader.load();
            var finestra = new javafx.stage.Stage();
            finestra.setTitle("Certificato del servizio");
            finestra.initOwner(certificati.getScene().getWindow());
            finestra.initModality(javafx.stage.Modality.WINDOW_MODAL);
            finestra.setScene(new javafx.scene.Scene(vista));
            finestra.setOnCloseRequest(e -> { if (controller.inCorso()) e.consume(); });
            finestra.show();
        } catch (java.io.IOException e) {
            messaggio.setText("Impossibile aprire il certificato. Riprova.");
        }
    }
}
