package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.SessioneUtente;
import it.disagili.turnogiusto.service.StoricoScambiService;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Function;

/** US16. Una sola lettura per aggiornamento, poi le ricerche usano i dati già caricati. */
public class StoricoScambiController {
    @FXML private TableView<VoceStoricoScambio> tabella;
    @FXML private TableColumn<VoceStoricoScambio, String> primo, secondo, offerto, ricevuto, esito, autore, incarico;
    @FXML private ComboBox<Persona> persona, responsabile;
    @FXML private ComboBox<Servizio> servizio;
    @FXML private ComboBox<StatoScambio> stato;
    @FXML private ComboBox<String> tipo;
    @FXML private DatePicker dal, al;
    @FXML private Button apri, ricarica, cerca, azzera;
    @FXML private Label messaggio;

    private final StoricoScambiService storico;
    private final Executor esecutore;
    private final Utente titolare = SessioneUtente.corrente().orElse(null);
    private List<VoceStoricoScambio> voci = List.of();
    private static final String TUTTI = "Tutti", ORDINARI = "Ordinari", CON_CAPO = "Con caposala",
            ENTRAMBI = "Tra due caposala";

    // L'ID distingue le persone omonime e rimane stabile tra due aggiornamenti.
    private record Persona(int id, String nome) {
        @Override public String toString() { return nome + " (#" + id + ")"; }
    }

    public StoricoScambiController() {
        this(new StoricoScambiService(), Thread::startVirtualThread);
    }

    StoricoScambiController(StoricoScambiService storico, Executor esecutore) {
        this.storico = storico;
        this.esecutore = esecutore;
    }

    @FXML private void initialize() {
        servizio.getItems().setAll(Servizio.values());
        tipo.getItems().setAll(TUTTI, ORDINARI, CON_CAPO, ENTRAMBI);
        tipo.setValue(TUTTI);
        stato.getItems().setAll(StatoScambio.values());
        stato.setConverter(new StringConverter<>() {
            @Override public String toString(StatoScambio valore) { return valore == null ? TUTTI : descrivi(valore); }
            @Override public StatoScambio fromString(String testo) { throw new UnsupportedOperationException(); }
        });
        colonna(primo, VoceStoricoScambio::nomeRichiedente);
        colonna(secondo, VoceStoricoScambio::nomeDestinatario);
        colonna(offerto, v -> GestioneScambiController.descrivi(v.richiesta().turnoRichiedente()));
        colonna(ricevuto, v -> GestioneScambiController.descrivi(v.richiesta().turnoDestinatario()));
        colonna(esito, v -> descrivi(v.richiesta().stato()));
        colonna(autore, v -> Objects.requireNonNullElse(v.responsabile(), "—"));
        colonna(incarico, StoricoScambiController::tipologia);
        tabella.setRowFactory(t -> new TableRow<>() {
            @Override protected void updateItem(VoceStoricoScambio voce, boolean vuota) {
                super.updateItem(voce, vuota);
                // JavaFX riutilizza le righe durante lo scorrimento.
                getStyleClass().remove("con-caposala");
                if (!vuota && voce != null && voce.conCaposala()) getStyleClass().add("con-caposala");
            }
            {
                setOnMouseClicked(e -> { if (!isEmpty() && e.getClickCount() == 2) dettaglio(); });
            }
        });
        esito.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String testo, boolean vuota) {
                super.updateItem(testo, vuota);
                setText(vuota ? null : testo);
                if (vuota || testo == null) { setStyle(""); return; }
                String colore = switch (getTableView().getItems().get(getIndex()).richiesta().stato()) {
                    case APPROVATO -> "#166534";
                    case RIFIUTATO, RIFIUTATO_COLLEGA -> "#a32525";
                    case ANNULLATO, SCADUTO -> "#475569";
                    default -> "#924600";
                };
                setStyle("-fx-text-fill: " + colore + "; -fx-font-weight: bold;");
            }
        });
        apri.disableProperty().bind(tabella.getSelectionModel().selectedItemProperty().isNull());
    }

    private static void colonna(TableColumn<VoceStoricoScambio, String> colonna,
                                Function<VoceStoricoScambio, String> testo) {
        colonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(testo.apply(c.getValue())));
    }

    static String descrivi(StatoScambio stato) {
        return switch (stato) {
            case IN_ATTESA_COLLEGA -> "In attesa del collega";
            case IN_ATTESA_CAPOSALA -> "In attesa del caposala";
            case IN_ATTESA_TITOLARE -> "In attesa del titolare";
            case RIFIUTATO_COLLEGA -> "Rifiutato dal collega";
            case RIFIUTATO -> "Rifiutato dal responsabile";
            case SCADUTO -> "Scaduto";
            case ANNULLATO -> "Annullato";
            case APPROVATO -> "Approvato";
        };
    }

    static String tipologia(VoceStoricoScambio v) {
        return switch (v.incarichi()) {
            case SCONOSCIUTI -> "Incarichi non registrati";
            case ORDINARIO -> "Ordinario";
            case ENTRAMBI -> ENTRAMBI;
            case ALMENO_UNO -> "Almeno un caposala";
            default -> CON_CAPO;
        };
    }

    private boolean autorizzato() {
        if (titolare != null && titolare.isTitolare() && SessioneUtente.corrente().filter(titolare::equals).isPresent())
            return true;
        svuota();
        messaggio.setText("Storico riservato al titolare. Verifica la sessione.");
        return false;
    }

    private void svuota() {
        voci = List.of();
        tabella.getItems().clear();
        persona.getItems().clear();
        responsabile.getItems().clear();
        persona.setValue(null);
        responsabile.setValue(null);
    }

    @FXML void aggiorna() {
        if (!autorizzato() || ricarica.isDisabled()) return;
        occupato(true);
        messaggio.setText("Caricamento degli scambi…");
        var lavoro = new Task<List<VoceStoricoScambio>>() {
            @Override protected List<VoceStoricoScambio> call() throws Exception { return storico.elenco(titolare); }
        };
        lavoro.setOnSucceeded(e -> {
            occupato(false);
            if (!autorizzato()) return;
            voci = lavoro.getValue();
            Map<Integer, String> persone = new HashMap<>(), autori = new HashMap<>();
            for (var v : voci) {
                persone.put(v.richiesta().richiedenteId(), v.richiedente());
                persone.put(v.richiesta().destinatarioId(), v.destinatario());
                if (v.richiesta().responsabileId() != null && v.responsabile() != null)
                    autori.put(v.richiesta().responsabileId(), v.responsabile());
            }
            popola(persona, persone);
            popola(responsabile, autori);
            cerca();
        });
        lavoro.setOnFailed(e -> {
            occupato(false);
            svuota();
            messaggio.setText("Impossibile leggere lo storico. Verifica la connessione e le migrazioni 16 e 17.");
        });
        esecutore.execute(lavoro);
    }

    private void occupato(boolean valore) {
        ricarica.setDisable(valore);
        cerca.setDisable(valore);
        azzera.setDisable(valore);
        tabella.setDisable(valore);
        tabella.getSelectionModel().clearSelection();
    }

    private static void popola(ComboBox<Persona> campo, Map<Integer, String> nomi) {
        var selezione = campo.getValue();
        campo.getItems().setAll(nomi.entrySet().stream().map(e -> new Persona(e.getKey(), e.getValue()))
                .sorted(Comparator.comparing(Persona::nome, String.CASE_INSENSITIVE_ORDER).thenComparingInt(Persona::id)).toList());
        campo.setValue(campo.getItems().stream().filter(p -> selezione != null && p.id() == selezione.id())
                .findFirst().orElse(null));
    }

    @FXML private void cerca() {
        if (!autorizzato()) return;
        try {
            Boolean capo = TUTTI.equals(tipo.getValue()) ? null : !ORDINARI.equals(tipo.getValue());
            var filtro = new FiltroStoricoScambi(persona.getValue() == null ? null : persona.getValue().id(),
                    dal.getValue(), al.getValue(), servizio.getValue(), stato.getValue(),
                    responsabile.getValue() == null ? null : responsabile.getValue().id(), capo);
            mostra(filtro);
        } catch (IllegalArgumentException e) {
            tabella.getItems().clear();
            messaggio.setText(e.getMessage());
        }
    }

    private void mostra(FiltroStoricoScambi filtro) {
        var risultati = storico.filtra(voci, filtro);
        if (ENTRAMBI.equals(tipo.getValue())) risultati = risultati.stream()
                .filter(v -> v.incarichi() == VoceStoricoScambio.Incarichi.ENTRAMBI).toList();
        tabella.getSelectionModel().clearSelection();
        tabella.getItems().setAll(risultati);
        tabella.sort();
        messaggio.setText("Risultati: " + risultati.size() + " su " + voci.size()
                + (ENTRAMBI.equals(tipo.getValue()) ? " · Solo incarichi individuali verificabili." : ""));
    }

    @FXML private void azzera() {
        if (!autorizzato()) return;
        persona.setValue(null);
        responsabile.setValue(null);
        servizio.setValue(null);
        stato.setValue(null);
        dal.setValue(null);
        al.setValue(null);
        tipo.setValue(TUTTI);
        mostra(FiltroStoricoScambi.senzaFiltri());
    }

    @FXML private void dettaglio() {
        var voce = tabella.getSelectionModel().getSelectedItem();
        if (voce == null || !autorizzato() || ricarica.isDisabled()) return;
        try {
            var loader = new FXMLLoader(getClass().getResource("dettaglio-storico-scambio-view.fxml"));
            var finestra = new Stage();
            finestra.initOwner(tabella.getScene().getWindow());
            finestra.initModality(Modality.WINDOW_MODAL);
            finestra.setTitle("Dettaglio scambio");
            finestra.setScene(new Scene(loader.load()));
            loader.<DettaglioStoricoScambioController>getController().mostra(voce);
            finestra.show();
        } catch (IOException e) {
            messaggio.setText("Impossibile aprire il dettaglio dello scambio.");
        }
    }
}
