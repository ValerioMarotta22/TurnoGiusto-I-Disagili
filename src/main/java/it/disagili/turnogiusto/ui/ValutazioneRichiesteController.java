package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** US11: dati e simulazioni in background; solo la presentazione sul thread JavaFX. */
public class ValutazioneRichiesteController {
    @FXML private TableView<RichiestaAssenza> tabella;
    @FXML private TextArea nota;
    @FXML private Button approva, rifiuta, aggiorna, verificaCopertura;
    @FXML private Label messaggio, copertura;
    private final ValutazioneRichiesteService service;
    private final CoperturaRichiestaService coperturaService;
    private final Utente utente;
    private final Map<Integer, CoperturaRichiestaService.Esito> esiti = new HashMap<>();
    private boolean occupato;

    public ValutazioneRichiesteController() {
        this(new ValutazioneRichiesteService(), SessioneUtente.corrente().orElse(null));
    }
    ValutazioneRichiesteController(ValutazioneRichiesteService service, Utente utente) {
        this(service, utente, new CoperturaRichiestaService());
    }
    ValutazioneRichiesteController(ValutazioneRichiesteService service, Utente utente,
                                  CoperturaRichiestaService coperturaService) {
        this.service = service;
        this.utente = utente;
        this.coperturaService = coperturaService;
    }

    @FXML private void initialize() {
        TabellaRichiesteAssenza.configura(tabella, true);
        TableColumn<RichiestaAssenza, String> colonna = new TableColumn<>("Copertura dopo approvazione");
        colonna.setPrefWidth(200);
        colonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                c.getValue().stato() != StatoRichiestaAssenza.IN_ATTESA ? "Già valutata"
                        : esiti.containsKey(c.getValue().id()) ? titolo(esiti.get(c.getValue().id()).stato())
                        : "Seleziona per verificare"));
        tabella.getColumns().add(5, colonna);
        tabella.getSelectionModel().selectedItemProperty().addListener((o, prima, scelta) -> {
            nota.setText(scelta == null ? "" : scelta.notaValutazione());
            mostraCopertura(scelta == null ? null : esiti.get(scelta.id()));
            aggiornaPulsanti();
            if (inAttesa(scelta) && !occupato) onVerificaCopertura();
        });
        aggiornaPulsanti();
        if (autorizzato()) onAggiorna();
        else messaggio.setText("Questa pagina è riservata al titolare.");
    }

    private boolean autorizzato() { return Autorizzazioni.consentita(utente, Funzione.VALUTA_RICHIESTE); }
    private boolean inAttesa(RichiestaAssenza r) { return r != null && r.stato() == StatoRichiestaAssenza.IN_ATTESA; }
    private void aggiornaPulsanti() {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        boolean attiva = autorizzato() && !occupato && inAttesa(scelta);
        approva.setDisable(!attiva || !esiti.containsKey(scelta == null ? 0 : scelta.id()));
        rifiuta.setDisable(!attiva);
        nota.setDisable(!attiva);
        verificaCopertura.setDisable(!attiva);
        aggiorna.setDisable(!autorizzato() || occupato);
        // Una sola simulazione alla volta: nessun risultato sulla richiesta sbagliata.
        tabella.setDisable(occupato);
    }

    @FXML private void onVerificaCopertura() {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        if (!autorizzato() || occupato || !inAttesa(scelta)) return;
        esiti.remove(scelta.id());
        copertura.setStyle("");
        copertura.setText("Verifica della copertura in corso per la richiesta #" + scelta.id() + "…");
        esegui(() -> coperturaService.verifica(utente, scelta), risultato -> {
            esiti.put(scelta.id(), risultato);
            mostraCopertura(risultato);
            messaggio.setText("Anteprima aggiornata. La decisione resta al titolare; i piani salvati non cambiano.");
        }, "Copertura non verificata. Premi Verifica copertura per riprovare.");
    }

    @FXML private void onApprova() { valuta(StatoRichiestaAssenza.APPROVATA); }
    @FXML private void onRifiuta() { valuta(StatoRichiestaAssenza.RIFIUTATA); }
    private void valuta(StatoRichiestaAssenza esito) {
        RichiestaAssenza scelta = tabella.getSelectionModel().getSelectedItem();
        if (occupato || !inAttesa(scelta)) return;
        String testoNota = nota.getText();
        esegui(() -> {
            service.valuta(utente, scelta, esito, testoNota);
            // Una lettura fallita dopo il commit non deve sembrare un'approvazione fallita.
            try { return service.richieste(utente); }
            catch (SQLException e) { return null; }
        }, elenco -> {
            esiti.clear();
            tabella.getItems().setAll(elenco == null ? List.of() : elenco);
            tabella.getSelectionModel().clearSelection();
            mostraCopertura(null);
            messaggio.setText("Richiesta #" + scelta.id() + ": " + esito + "."
                    + (esito == StatoRichiestaAssenza.APPROVATA ? " Assenza registrata. Verifica e aggiorna i piani già salvati." : "")
                    + (elenco == null ? " Elenco non aggiornato: premi Aggiorna." : ""));
        }, "Valutazione non riuscita. Controlla il database e aggiorna l'elenco.");
    }

    @FXML private void onAggiorna() {
        if (occupato || !autorizzato()) return;
        esiti.clear();
        tabella.getSelectionModel().clearSelection();
        mostraCopertura(null);
        esegui(() -> service.richieste(utente), elenco -> {
            tabella.getItems().setAll(elenco);
            messaggio.setText("Seleziona una richiesta in attesa: la copertura viene verificata prima della decisione.");
        }, "Impossibile leggere le richieste. Verifica accesso e database.");
    }

    private <T> void esegui(Callable<T> azione, Consumer<T> completata, String errore) {
        occupato = true;
        aggiornaPulsanti();
        Task<T> task = new Task<>() { @Override protected T call() throws Exception { return azione.call(); } };
        task.setOnSucceeded(e -> {
            // Sospende i listener finche' tutti i dati sono aggiornati.
            completata.accept(task.getValue());
            occupato = false;
            tabella.refresh();
            aggiornaPulsanti();
        });
        task.setOnFailed(e -> {
            occupato = false;
            Throwable causa = task.getException();
            messaggio.setText(causa instanceof IllegalArgumentException || causa instanceof IllegalStateException
                    || causa instanceof SecurityException ? causa.getMessage() : errore);
            if (copertura.getText().contains("in corso")) copertura.setText(errore);
            tabella.refresh();
            aggiornaPulsanti();
        });
        Thread worker = new Thread(task, "valutazione-richieste");
        worker.setDaemon(true);
        worker.start();
    }

    private void mostraCopertura(CoperturaRichiestaService.Esito esito) {
        if (esito == null) {
            copertura.setText("Seleziona una richiesta in attesa per verificarne la copertura.");
            copertura.setStyle("");
            return;
        }
        String colore = switch (esito.stato()) {
            case COPERTO -> "#e4f4e8";
            case NON_COPERTO -> "#fde8e8";
            case DA_VERIFICARE -> "#fff3cd";
        };
        copertura.setStyle("-fx-background-color: " + colore + "; -fx-padding: 10; -fx-background-radius: 8;");
        StringBuilder testo = new StringBuilder(titolo(esito.stato()));
        if (esito.settimane().size() > 1) testo.append("\nLe settimane sono simulate separatamente sui piani confinanti salvati: verificare anche la pianificazione complessiva.");
        for (var settimana : esito.settimane()) {
            testo.append("\n\nSettimana del ").append(settimana.lunedi()).append(": ").append(titolo(settimana.stato()));
            settimana.dettagli().forEach(d -> testo.append("\n").append(d));
        }
        copertura.setText(testo.toString());
    }
    private String titolo(CoperturaRichiestaService.Stato stato) {
        return switch (stato) {
            case COPERTO -> "Fabbisogno copribile";
            case NON_COPERTO -> "Fabbisogno non coperto";
            case DA_VERIFICARE -> "Copertura da verificare";
        };
    }
}
