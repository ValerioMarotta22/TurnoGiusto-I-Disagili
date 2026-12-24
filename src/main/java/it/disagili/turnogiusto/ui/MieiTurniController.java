package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.MieiTurniService;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.util.converter.LocalDateStringConverter;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;

/**
 * La pagina del dipendente: i suoi turni di una settimana. Sola lettura.
 * Il dipendente e' quello che ha fatto l'accesso (SessioneUtente): non c'e' nessun modo di scegliere un altro.
 */
public class MieiTurniController {

    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.ITALIAN);
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ITALIAN);
    private static final DateTimeFormatter ORA = DateTimeFormatter.ofPattern("HH:mm");

    @FXML private DatePicker settimana;
    @FXML private Button mostra;
    @FXML private Label intervallo;
    @FXML private TableView<Turno> tabella;
    @FXML private TableColumn<Turno, String> giornoColonna;
    @FXML private TableColumn<Turno, String> servizioColonna;
    @FXML private TableColumn<Turno, String> orarioColonna;
    @FXML private TableColumn<Turno, String> ruoloColonna;
    @FXML private TableColumn<Turno, String> caposalaColonna;
    private java.util.List<MieiTurniService.CaposalaServizio> caposala = java.util.List.of();

    // Nome e incarico arrivano dallo stesso piano; la pagina resta di sola lettura.
    private String testoCaposala(Turno turno) {
        return caposala.stream().filter(c -> c.giorno().equals(turno.inizio().toLocalDate())
                && c.servizio() == turno.servizio()).findFirst().map(c -> {
                    if (!c.presente()) return c.nome() + " — da riassegnare";
                    return utente != null && java.util.Objects.equals(utente.dipendenteId(), c.dipendenteId())
                            ? "Sei il caposala" : c.nome();
                }).orElse("Da assegnare");
    }
    @FXML private Label totale;
    @FXML private Label messaggio;

    private final MieiTurniService servizio;
    private final Utente utente;
    private it.disagili.turnogiusto.service.GestioneCaposalaService gestioneCaposala =
            new it.disagili.turnogiusto.service.GestioneCaposalaService();
    private java.util.concurrent.Executor esecutoreCodice = lavoro -> {
        Thread thread = new Thread(lavoro, "codice-caposala");
        thread.setDaemon(true);
        thread.start();
    };
    // Il codice appartiene al servizio, non alla cella grafica (JavaFX ricicla le celle).
    private record ServizioCodice(LocalDate giorno, it.disagili.turnogiusto.model.Servizio servizio) {
        static ServizioCodice di(Turno turno) {
            return new ServizioCodice(turno.inizio().toLocalDate(), turno.servizio());
        }
    }
    private final java.util.Map<ServizioCodice, String> codici = new java.util.HashMap<>();
    private ServizioCodice codiceInLettura;
    private long versioneCodice;
    private boolean codiceInCorso;
    private boolean controllaSessione;

    // JavaFX può accettare la scrittura anche se gli appunti di sistema non sono leggibili.
    // Le due operazioni separate permettono di provare anche questa condizione.
    interface Appunti {
        boolean scrivi(String testo);
        String leggi();
    }

    private Appunti appunti = new Appunti() {
        @Override public boolean scrivi(String testo) {
            var contenuto = new ClipboardContent();
            contenuto.putString(testo);
            return Clipboard.getSystemClipboard().setContent(contenuto);
        }

        @Override public String leggi() {
            return Clipboard.getSystemClipboard().getString();
        }
    };

    // Uso normale: il dipendente e' quello collegato in questo momento.
    public MieiTurniController() {
        this(new MieiTurniService(), SessioneUtente.corrente().orElse(null));
        controllaSessione = true;
    }

    // Per i test: service finto e utente deciso dal test.
    MieiTurniController(MieiTurniService servizio, Utente utente) {
        this.servizio = servizio;
        this.utente = utente;
    }

    MieiTurniController(MieiTurniService servizio, Utente utente,
                        it.disagili.turnogiusto.service.GestioneCaposalaService gestione,
                        java.util.concurrent.Executor esecutore) {
        this(servizio, utente);
        gestioneCaposala = gestione;
        esecutoreCodice = esecutore;
    }

    MieiTurniController(MieiTurniService servizio, Utente utente,
                        it.disagili.turnogiusto.service.GestioneCaposalaService gestione,
                        java.util.concurrent.Executor esecutore, Appunti appunti) {
        this(servizio, utente, gestione, esecutore);
        this.appunti = appunti;
    }

    /** Il repository ricontrolla identita, incarico e fine effettiva del servizio. */
    void mostraCodice(Turno turno) {
        if (codiceInCorso || turno == null || !testoCaposala(turno).equals("Sei il caposala")) return;
        if (controllaSessione && !java.util.Objects.equals(utente, SessioneUtente.corrente().orElse(null))) return;
        long versione = ++versioneCodice;
        codiceInCorso = true;
        var chiave = ServizioCodice.di(turno);
        codiceInLettura = chiave;
        codici.remove(chiave);
        tabella.refresh();
        info("Lettura del codice in corso…");
        var lavoro = new javafx.concurrent.Task<it.disagili.turnogiusto.model.AccessoServizioCaposala>() {
            @Override protected it.disagili.turnogiusto.model.AccessoServizioCaposala call() throws SQLException {
                return gestioneCaposala.ottieniCodice(utente, turno.inizio().toLocalDate(), turno.servizio());
            }
        };
        lavoro.setOnSucceeded(e -> {
            if (versione != versioneCodice) return;
            codiceInCorso = false;
            codiceInLettura = null;
            if (controllaSessione && !java.util.Objects.equals(utente, SessioneUtente.corrente().orElse(null))) {
                codici.clear(); tabella.refresh(); return;
            }
            codici.put(chiave, lavoro.getValue().codice());
            tabella.refresh();
            info("Codice per " + turno.servizio() + " del " + turno.inizio().format(DATA)
                    + ". Usalo in Gestione caposala; scade alla fine del servizio.");
        });
        lavoro.setOnFailed(e -> {
            if (versione != versioneCodice) return;
            codiceInCorso = false;
            codiceInLettura = null;
            tabella.refresh();
            errore(lavoro.getException() instanceof IllegalArgumentException
                    ? "Incarico non disponibile o servizio terminato. Aggiorna i turni."
                    : "Impossibile leggere il codice. Verifica che il database sia aggiornato e riprova.");
        });
        try { esecutoreCodice.execute(lavoro); }
        catch (RuntimeException e) {
            codiceInCorso = false;
            codiceInLettura = null;
            tabella.refresh();
            errore("Impossibile avviare la lettura del codice. Riprova.");
        }
    }

    private void copiaCodice(ServizioCodice servizio, TextField campo) {
        if (controllaSessione && !java.util.Objects.equals(utente, SessioneUtente.corrente().orElse(null))) return;
        String codice = codici.get(servizio);
        if (codice == null) return;
        boolean verificato;
        try {
            verificato = appunti.scrivi(codice) && codice.equals(appunti.leggi());
        } catch (RuntimeException indisponibili) {
            // Il sistema può negare l'accesso. Non riportiamo dati degli appunti nel messaggio.
            verificato = false;
        }
        if (verificato) {
            info("Codice copiato per " + servizio.servizio() + " del " + servizio.giorno().format(DATA) + ".");
        } else {
            campo.requestFocus();
            campo.selectAll();
            errore("Copia non verificata. Usa il comando Copia sul testo selezionato o riprova.");
        }
    }

    @FXML
    private void initialize() {
        settimana.setConverter(new LocalDateStringConverter(DATA, DATA));
        settimana.setValue(LocalDate.now());
        // Solo i propri incarichi colorano la riga; azzeriamo lo stile delle righe riciclate.
        tabella.setRowFactory(t -> new javafx.scene.control.TableRow<>() {
            @Override protected void updateItem(Turno turno, boolean vuota) {
                super.updateItem(turno, vuota);
                boolean mio = !vuota && turno != null && utente != null && caposala.stream().anyMatch(c ->
                        c.presente() && java.util.Objects.equals(utente.dipendenteId(), c.dipendenteId())
                        && c.giorno().equals(turno.inizio().toLocalDate()) && c.servizio() == turno.servizio());
                setStyle(mio ? "-fx-background-color: #b3e5fc;" : "");
            }
        });
        caposalaColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(testoCaposala(c.getValue())));
        caposalaColonna.setCellFactory(colonna -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String testo, boolean vuota) {
                super.updateItem(testo, vuota);
                setText(null);
                setGraphic(null); // Le celle sono riutilizzate: non lasciare codici o pulsanti di altre righe.
                if (vuota || testo == null) return;
                if (testo.equals("Sei il caposala")) {
                    Turno turno = getTableRow().getItem();
                    if (turno == null) return;
                    var chiave = ServizioCodice.di(turno);
                    var incarico = new Label(testo);
                    incarico.getStyleClass().add("incarico-personale");
                    var contenitore = new javafx.scene.layout.VBox(6, incarico);
                    String codice = codici.get(chiave);
                    if (codice == null) {
                        Button mostraCodice = new Button(chiave.equals(codiceInLettura) ? "Caricamento…" : "Mostra codice");
                        mostraCodice.getStyleClass().add("mostra-codice-riga");
                        mostraCodice.setDisable(codiceInCorso);
                        mostraCodice.setOnAction(e -> MieiTurniController.this.mostraCodice(turno));
                        contenitore.getChildren().add(mostraCodice);
                    } else {
                        var campo = new TextField(codice);
                        campo.setEditable(false);
                        campo.setAccessibleText("Codice per " + chiave.servizio() + " del " + chiave.giorno().format(DATA));
                        campo.getStyleClass().add("codice-servizio-riga");
                        campo.setMinWidth(0);
                        campo.setPrefColumnCount(32);
                        Button copia = new Button("Copia");
                        copia.getStyleClass().add("copia-codice-riga");
                        copia.setAccessibleText("Copia " + campo.getAccessibleText());
                        copia.setOnAction(e -> copiaCodice(chiave, campo));
                        var riga = new javafx.scene.layout.HBox(6, campo, copia);
                        riga.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                        javafx.scene.layout.HBox.setHgrow(campo, javafx.scene.layout.Priority.ALWAYS);
                        contenitore.getChildren().add(riga);
                    }
                    setGraphic(contenitore);
                } else setText(testo);
            }
        });
        giornoColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().inizio().format(GIORNO)));
        servizioColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().servizio().toString()));
        orarioColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                c.getValue().inizio().format(ORA) + " - " + c.getValue().fine().format(ORA)));
        ruoloColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().ruolo().toString()));

        // Solo un dipendente ha turni suoi. Senza accesso, o per il titolare, la pagina non ha senso.
        if (utente == null || utente.dipendenteId() == null) {
            mostra.setDisable(true);
            messaggio.setText("Questa pagina è riservata ai dipendenti che hanno fatto l'accesso.");
            return;
        }
        onMostra(); // all'apertura si vede subito la settimana corrente
    }

    @FXML
    private void onMostra() {
        versioneCodice++;
        codiceInCorso = false;
        codiceInLettura = null;
        codici.clear();
        if (utente == null || utente.dipendenteId() == null) {
            return;
        }
        LocalDate scelto = settimana.getValue() == null ? LocalDate.now() : settimana.getValue();
        LocalDate lunedi = scelto.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        intervallo.setText("Settimana dal " + lunedi.format(DATA) + " al " + lunedi.plusDays(6).format(DATA));
        try {
            MieiTurniService.Settimana risultato = servizio.turniDi(utente.dipendenteId(), lunedi);
            caposala = risultato.caposala();
            tabella.getItems().setAll(risultato.turni());
            tabella.refresh();
            if (!risultato.pianoPresente()) {
                totale.setText("");
                info("Per questa settimana il titolare non ha ancora preparato il piano.");
            } else if (risultato.turni().isEmpty()) {
                totale.setText("Ore pianificate: 0");
                info("In questa settimana non hai turni.");
            } else {
                totale.setText("Ore pianificate: " + testoDurata(risultato.durata()));
                info("Questi sono i tuoi turni della settimana.");
            }
        } catch (SQLException eccezione) {
            caposala = java.util.List.of();
            tabella.getItems().clear();
            totale.setText("");
            errore("Impossibile leggere i turni. Controlla che il database sia acceso (docker compose up -d).");
        }
    }

    private static String testoDurata(Duration durata) {
        long ore = durata.toHours();
        long minuti = durata.toMinutesPart();
        return minuti == 0 ? ore + " h" : ore + " h " + minuti + " min";
    }

    private void info(String testo) {
        messaggio.setText(testo);
        messaggio.getStyleClass().remove("errore");
    }

    private void errore(String testo) {
        messaggio.setText(testo);
        if (!messaggio.getStyleClass().contains("errore")) {
            messaggio.getStyleClass().add("errore");
        }
    }
}
