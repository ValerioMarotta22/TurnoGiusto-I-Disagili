package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.PostoAssegnato;
import it.disagili.turnogiusto.model.PropostaSostituzione;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.Autorizzazioni;
import it.disagili.turnogiusto.service.Funzione;
import it.disagili.turnogiusto.service.SessioneUtente;
import it.disagili.turnogiusto.service.SostituzioneService;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;

/** US13A/B. La vista conserva una sola anteprima e la scarta al cambio di data o di riga. */
public class SostituzioniController {
    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.ITALIAN);
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    @FXML private ScrollPane pagina;
    @FXML private DatePicker data;
    @FXML private TableView<PostoAssegnato> tabellaSostituzioni;
    @FXML private Label periodo, dettaglio, ore, messaggio;
    @FXML private Button carica, cerca, assegna, annulla;
    @FXML private CheckBox autorizza;
    private final SostituzioneService service;
    private final Utente utente;
    private PropostaSostituzione proposta;
    private boolean occupato;

    public SostituzioniController() {
        this(new SostituzioneService(), SessioneUtente.corrente().orElse(null));
    }

    SostituzioniController(SostituzioneService service, Utente utente) {
        this.service = service;
        this.utente = utente;
    }

    @FXML private void initialize() {
        colonna("Giorno", 102, p -> p.inizio().format(GIORNO));
        colonna("Servizio", 96, p -> p.servizio().toString());
        colonna("Orario", 152, p -> p.inizio().toLocalTime() + " – " + p.fine().toLocalTime()
                + (p.fine().toLocalDate().equals(p.inizio().toLocalDate()) ? "" : " (+1)"));
        colonna("Ruolo", 133, p -> p.ruolo().toString());
        colonna("Dipendente", 245, p -> p.nome() + (p.caposala() ? " · Caposala" : ""));
        var stato = colonna("Stato", 150, p -> p.assente() ? "Assente" : "In programma");
        stato.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String testo, boolean vuota) {
                super.updateItem(testo, vuota);
                setText(vuota ? null : testo);
                // Le celle sono riutilizzate quando si scorre o si ricarica la settimana.
                setStyle(!vuota && getTableRow() != null && getTableRow().getItem() != null && getTableRow().getItem().assente()
                        ? "-fx-background-color: #fce8e6; -fx-text-fill: #932621; -fx-font-weight: bold;" : "");
            }
        });
        // Se le colonne non entrano, la tabella scorre in orizzontale. Restano leggibili
        // anche il giorno di fine dei turni notturni e lo stato dell'assenza.
        double larghezzaColonne = tabellaSostituzioni.getColumns().stream()
                .mapToDouble(TableColumn::getPrefWidth).sum();
        tabellaSostituzioni.widthProperty().addListener((o, prima, ora) ->
                tabellaSostituzioni.setColumnResizePolicy(ora.doubleValue() >= larghezzaColonne
                        ? TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN
                        : TableView.UNCONSTRAINED_RESIZE_POLICY));
        tabellaSostituzioni.getSelectionModel().selectedItemProperty().addListener((o, prima, scelta) -> {
            azzeraProposta();
            if (scelta == null) messaggio.setText("Seleziona la persona da sostituire.");
            else messaggio.setText(scelta.caposala()
                    ? "L'incarico di caposala va riassegnato da Modifica piano."
                    : "Premi Trova sostituto per verificare il piano aggiornato.");
        });
        autorizza.selectedProperty().addListener((o, prima, ora) -> aggiornaComandi());
        data.setValue(LocalDate.now());
        data.valueProperty().addListener((o, prima, ora) -> {
            tabellaSostituzioni.getItems().clear();
            periodo.setText("");
            azzeraProposta();
            messaggio.setText("Carica il piano della settimana selezionata.");
        });
        azzeraProposta();
        messaggio.setText(consentito() ? "Carica il piano per vedere i turni che devono ancora iniziare."
                : "Questa pagina è riservata al titolare.");
    }

    private TableColumn<PostoAssegnato, String> colonna(String titolo, int larghezza,
                                                       Function<PostoAssegnato, String> testo) {
        var colonna = new TableColumn<PostoAssegnato, String>(titolo);
        colonna.setPrefWidth(larghezza);
        colonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(testo.apply(c.getValue())));
        tabellaSostituzioni.getColumns().add(colonna);
        return colonna;
    }

    private boolean consentito() {
        return Autorizzazioni.consentita(utente, Funzione.SOSTITUZIONI);
    }

    private void aggiornaComandi() {
        boolean bloccato = occupato || !consentito();
        data.setDisable(bloccato);
        carica.setDisable(bloccato || data.getValue() == null);
        tabellaSostituzioni.setDisable(bloccato);
        cerca.setDisable(bloccato || tabellaSostituzioni.getSelectionModel().isEmpty());
        autorizza.setDisable(bloccato);
        assegna.setDisable(bloccato || proposta == null || (autorizza.isVisible() && !autorizza.isSelected()));
        annulla.setDisable(bloccato || proposta == null);
    }

    private void azzeraProposta() {
        proposta = null;
        messaggio.getStyleClass().remove("errore");
        autorizza.setSelected(false);
        autorizza.setVisible(false);
        autorizza.setManaged(false);
        dettaglio.setText(tabellaSostituzioni.getSelectionModel().isEmpty()
                ? "Seleziona la persona da sostituire." : "Nessuna proposta attiva");
        ore.setText("");
        aggiornaComandi();
    }

    @FXML private void onCarica() {
        LocalDate lunedi = data.getValue().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        tabellaSostituzioni.getItems().clear();
        azzeraProposta();
        periodo.setText(lunedi.format(DATA) + " – " + lunedi.plusDays(6).format(DATA));
        esegui(() -> service.elenco(utente, lunedi), posti -> {
            tabellaSostituzioni.getItems().setAll(posti);
            messaggio.setText(posti.isEmpty()
                    ? "Nessun turno futuro assegnato. Verifica di aver salvato il piano della settimana."
                    : "Seleziona un'assegnazione. Le assenze registrate compaiono per prime.");
        });
    }

    @FXML private void onCerca() {
        PostoAssegnato posto = tabellaSostituzioni.getSelectionModel().getSelectedItem();
        azzeraProposta();
        esegui(() -> service.cerca(utente, posto), risultato -> {
            if (risultato.isEmpty()) {
                // La ricerca include già chi può subentrare con lo straordinario autorizzato.
                messaggio.setText("Nessun sostituto può coprire questo turno rispettando i vincoli contrattuali. "
                        + "Anche con lo straordinario restano obbligatori il giorno libero settimanale "
                        + "e le 11 ore di riposo tra i turni. Il piano resta invariato.");
                messaggio.getStyleClass().add("errore");
                // Prima di scorrere, calcola l'altezza del messaggio su più righe.
                pagina.applyCss();
                pagina.layout();
                pagina.setVvalue(pagina.getVmax());
                return;
            }
            proposta = risultato.get();
            dettaglio.setText(proposta.nomeSostituto() + " sostituisce " + posto.nome()
                    + " · " + posto.inizio().format(GIORNO) + " · " + posto.servizio());
            ore.setText("Settimana da " + durata(proposta.minutiPrima()) + " a "
                    + durata(proposta.minutiDopo()) + "   ·   Contratto di " + durata(proposta.limiteMinuti()));
            boolean extra = proposta.minutiStraordinario() > 0;
            autorizza.setText("Autorizzo " + durata(proposta.minutiStraordinario()) + " di straordinario in emergenza");
            autorizza.setManaged(extra);
            autorizza.setVisible(extra);
            messaggio.setText((extra ? "Il sostituto supera il monte ore settimanale. Per procedere, autorizza lo straordinario."
                    : "Sostituzione ordinaria. Premi Assegna e salva per aggiornare il piano.")
                    + (posto.caposala() ? " Riassegna anche l'incarico di caposala da Modifica piano." : ""));
        });
    }

    @FXML private void onAnnulla() {
        azzeraProposta();
        messaggio.setText("Proposta annullata. Il piano resta invariato.");
    }

    @FXML private void onAssegna() {
        var scelta = proposta;
        boolean consenso = autorizza.isSelected();
        esegui(() -> {
            service.conferma(utente, scelta, consenso);
            // Il commit è già avvenuto. Se la rilettura fallisce, evitiamo di suggerire un secondo salvataggio.
            try { return service.elenco(utente, scelta.posto().lunedi()); }
            catch (SQLException e) { return null; }
        }, elenco -> {
            tabellaSostituzioni.getSelectionModel().clearSelection();
            tabellaSostituzioni.getItems().clear();
            azzeraProposta();
            if (elenco != null) tabellaSostituzioni.getItems().setAll(elenco);
            messaggio.setText("Piano aggiornato. " + scelta.nomeSostituto() + " sostituisce " + scelta.posto().nome()
                    + "." + (scelta.minutiStraordinario() > 0
                    ? " Straordinario autorizzato di " + durata(scelta.minutiStraordinario()) + "." : "")
                    + (scelta.posto().caposala() ? " Riassegna il caposala da Modifica piano." : "")
                    + (elenco == null ? " Ricarica la settimana." : ""));
        });
    }

    private String durata(long minuti) {
        return "%d h %02d min".formatted(minuti / 60, minuti % 60);
    }

    /** JDBC e calcolo fuori dal thread grafico. Durante l'attesa non si può confermare due volte. */
    private <T> void esegui(Callable<T> azione, Consumer<T> completata) {
        if (occupato || !consentito()) return;
        occupato = true;
        aggiornaComandi();
        messaggio.setText("Verifica del piano in corso…");
        Task<T> lavoro = new Task<>() {
            @Override protected T call() throws Exception { return azione.call(); }
        };
        lavoro.setOnSucceeded(e -> {
            occupato = false;
            completata.accept(lavoro.getValue());
            aggiornaComandi();
        });
        lavoro.setOnFailed(e -> {
            occupato = false;
            azzeraProposta();
            Throwable errore = lavoro.getException();
            messaggio.setText(errore instanceof IllegalStateException || errore instanceof SecurityException
                    ? errore.getMessage() : "Operazione non riuscita. Controlla il database e la migrazione 15, poi ricarica.");
        });
        Thread.startVirtualThread(lavoro);
    }
}
