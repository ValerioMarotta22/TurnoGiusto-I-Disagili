package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.RiferimentoTurno;
import it.disagili.turnogiusto.model.StatoScambio;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.service.RichiestaScambioService;
import it.disagili.turnogiusto.service.RichiestaScambioService.Posto;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.util.StringConverter;
import javafx.util.converter.LocalDateStringConverter;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

/** US14: il dipendente propone uno scambio a un collega e risponde a quelli ricevuti. */
public class ScambiTurnoController {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ITALIAN);
    private static final DateTimeFormatter TURNO = DateTimeFormatter.ofPattern("EEE dd/MM HH:mm", Locale.ITALIAN);

    @FXML private DatePicker settimana;
    @FXML private ComboBox<Posto> mio, collega;
    @FXML private TextField motivo;
    @FXML private Button invia, aggiorna, accetta, rifiuta;
    @FXML private Label messaggio;
    @FXML private TableView<Voce> richieste;
    @FXML private TableColumn<Voce, String> verso, persona, dai, ricevi, stato;

    private final RichiestaScambioService servizio;
    private final Utente utente;

    public ScambiTurnoController() {
        this(new RichiestaScambioService(), SessioneUtente.corrente().orElse(null));
    }

    ScambiTurnoController(RichiestaScambioService servizio, Utente utente) {
        this.servizio = servizio;
        this.utente = utente;
    }

    @FXML private void initialize() {
        settimana.setConverter(new LocalDateStringConverter(DATA, DATA));
        settimana.setValue(LocalDate.now());
        mio.setConverter(testo(p -> descrivi(p.turno())));
        collega.setConverter(testo(p -> p.nome() + " · " + descrivi(p.turno())));
        verso.setCellValueFactory(c -> new ReadOnlyStringWrapper(inviata(c.getValue()) ? "Inviata" : "Ricevuta"));
        persona.setCellValueFactory(c -> new ReadOnlyStringWrapper(
                inviata(c.getValue()) ? c.getValue().destinatario() : c.getValue().richiedente()));
        dai.setCellValueFactory(c -> new ReadOnlyStringWrapper(descrivi(inviata(c.getValue())
                ? c.getValue().richiesta().turnoRichiedente() : c.getValue().richiesta().turnoDestinatario())));
        ricevi.setCellValueFactory(c -> new ReadOnlyStringWrapper(descrivi(inviata(c.getValue())
                ? c.getValue().richiesta().turnoDestinatario() : c.getValue().richiesta().turnoRichiedente())));
        stato.setCellValueFactory(c -> new ReadOnlyStringWrapper(testoStato(c.getValue())));
        richieste.getSelectionModel().selectedItemProperty().addListener((o, prima, scelta) -> abilitaRisposta(scelta));
        mio.valueProperty().addListener((o, prima, scelta) -> caricaColleghi(scelta));
        collega.valueProperty().addListener((o, prima, scelta) -> invia.setDisable(scelta == null));
        abilitaRisposta(null);
        invia.setDisable(true);
        onAggiorna();
    }

    @FXML private void onAggiorna() {
        esito("", false);
        ricarica();
    }

    @FXML private void onSettimana() {
        esito("", false);
        caricaMieiTurni();
    }

    @FXML private void onInvia() {
        Posto turno = mio.getValue();
        Posto scelto = collega.getValue();
        if (turno == null || scelto == null) return;
        try {
            servizio.invia(utente, turno.turno(), scelto, motivo.getText());
            motivo.clear();
            ricarica();
            esito("Richiesta inviata a " + scelto.nome() + ". Attende la sua risposta.", false);
        } catch (SQLException e) {
            erroreDatabase();
        } catch (RuntimeException e) {
            esito(e.getMessage(), true);
        }
    }

    @FXML private void onAccetta() { rispondi(true); }

    @FXML private void onRifiuta() { rispondi(false); }

    private void rispondi(boolean accettata) {
        Voce voce = richieste.getSelectionModel().getSelectedItem();
        if (voce == null) return;
        try {
            String testo;
            if (accettata) {
                var nuovo = servizio.accetta(utente, voce.richiesta());
                testo = "Scambio accettato. Ora decide il "
                        + (nuovo == StatoScambio.IN_ATTESA_TITOLARE ? "titolare." : "caposala.");
            } else {
                servizio.rifiuta(utente, voce.richiesta());
                testo = "Scambio rifiutato. I turni restano invariati.";
            }
            ricarica();
            esito(testo, false);
        } catch (SQLException e) {
            erroreDatabase();
        } catch (RuntimeException e) {
            ricarica();
            esito(e.getMessage(), true);
        }
    }

    private void ricarica() {
        try {
            richieste.getItems().setAll(servizio.elenco(utente));
            caricaMieiTurni();
        } catch (SQLException e) {
            richieste.getItems().clear();
            erroreDatabase();
        } catch (RuntimeException e) {
            esito(e.getMessage(), true);
        }
    }

    private void caricaMieiTurni() {
        collega.getItems().clear();
        mio.getSelectionModel().clearSelection();
        mio.getItems().clear();
        try {
            mio.getItems().setAll(servizio.mieiTurni(utente, settimana.getValue()));
            mio.setPromptText(mio.getItems().isEmpty() ? "Nessun turno scambiabile in questa settimana" : "Scegli il tuo turno");
        } catch (SQLException e) {
            erroreDatabase();
        } catch (RuntimeException e) {
            esito(e.getMessage(), true);
        }
    }

    private void caricaColleghi(Posto turno) {
        collega.getSelectionModel().clearSelection();
        collega.getItems().clear();
        if (turno == null) return;
        try {
            collega.getItems().setAll(servizio.turniDeiColleghi(utente, turno.turno()));
            collega.setPromptText(collega.getItems().isEmpty() ? "Nessun collega con cui scambiare" : "Scegli collega e turno");
        } catch (SQLException e) {
            erroreDatabase();
        } catch (RuntimeException e) {
            esito(e.getMessage(), true);
        }
    }

    private void abilitaRisposta(Voce voce) {
        boolean daRispondere = voce != null && !inviata(voce)
                && voce.richiesta().stato() == StatoScambio.IN_ATTESA_COLLEGA;
        accetta.setDisable(!daRispondere);
        rifiuta.setDisable(!daRispondere);
    }

    private boolean inviata(Voce voce) {
        return utente != null && Objects.equals(utente.dipendenteId(), voce.richiesta().richiedenteId());
    }

    private String testoStato(Voce voce) {
        var r = voce.richiesta();
        String testo = switch (r.stato()) {
            case IN_ATTESA_COLLEGA -> inviata(voce) ? "In attesa del collega" : "Aspetta la tua risposta";
            case IN_ATTESA_CAPOSALA -> "In attesa del caposala";
            case IN_ATTESA_TITOLARE -> "In attesa del titolare";
            case RIFIUTATO_COLLEGA -> "Rifiutato dal collega";
            case RIFIUTATO -> "Rifiutato dal responsabile";
            case APPROVATO -> "Approvato: turni aggiornati";
            case SCADUTO -> "Scaduto";
            case ANNULLATO -> "Annullato";
        };
        return r.motivazioneRifiuto() == null ? testo : testo + " — " + r.motivazioneRifiuto();
    }

    private static String descrivi(RiferimentoTurno turno) {
        return turno.inizio().format(TURNO) + " (" + turno.servizio() + ", " + turno.ruolo() + ")";
    }

    private static StringConverter<Posto> testo(java.util.function.Function<Posto, String> formato) {
        return new StringConverter<>() {
            @Override public String toString(Posto p) { return p == null ? "" : formato.apply(p); }
            @Override public Posto fromString(String s) { return null; }
        };
    }

    private void erroreDatabase() {
        esito("Impossibile leggere o salvare gli scambi. Controlla che il database sia acceso e aggiornato.", true);
    }

    private void esito(String testo, boolean errore) {
        messaggio.setText(testo);
        messaggio.getStyleClass().remove("errore");
        if (errore) messaggio.getStyleClass().add("errore");
        messaggio.setVisible(!testo.isEmpty());
        messaggio.setManaged(!testo.isEmpty());
    }
}
