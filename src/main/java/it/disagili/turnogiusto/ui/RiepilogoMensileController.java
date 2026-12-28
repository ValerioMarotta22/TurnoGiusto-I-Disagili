package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.ConsuntivoDipendente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.ConsuntivoService;
import it.disagili.turnogiusto.service.ResocontoConsulente;
import it.disagili.turnogiusto.service.SessioneUtente;
import it.disagili.turnogiusto.service.Tassazione;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.util.StringConverter;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** US18: retribuzioni del mese. US19: resoconto per il consulente del lavoro. */
public class RiepilogoMensileController {

    private static final DateTimeFormatter MESE = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ITALIAN);

    @FXML private ComboBox<YearMonth> mese;
    @FXML private Button esporta, aggiorna;
    @FXML private Label messaggio, totale;
    @FXML private TableView<ConsuntivoDipendente> tabella;
    @FXML private TableColumn<ConsuntivoDipendente, String> dipendente, ruolo, ordinarie, straordinarie,
            oreFerie, orePermessi, pagaOrdinaria, pagaStraordinaria, pagaFerie, paga, inps, irpef, bonus, netto,
            saldoFerie, saldoPermessi;

    private final ConsuntivoService servizio;
    private final Utente utente;
    // Il mese dei dati in tabella: l'esportazione non può usarne un altro.
    private YearMonth mostrato;

    public RiepilogoMensileController() {
        this(new ConsuntivoService(), SessioneUtente.corrente().orElse(null));
    }

    RiepilogoMensileController(ConsuntivoService servizio, Utente utente) {
        this.servizio = servizio;
        this.utente = utente;
    }

    @FXML private void initialize() {
        mese.setConverter(new StringConverter<>() {
            @Override public String toString(YearMonth m) { return m == null ? "" : m.format(MESE); }
            @Override public YearMonth fromString(String s) { return null; }
        });
        for (int i = 0; i < 24; i++) mese.getItems().add(YearMonth.now().minusMonths(i));
        mese.getSelectionModel().selectFirst();
        TabellaConsuntivo.colonna(dipendente, ConsuntivoDipendente::nomeCompleto);
        TabellaConsuntivo.colonna(ruolo, r -> r.ruolo().toString());
        TabellaConsuntivo.colonna(ordinarie, r -> TabellaConsuntivo.ore(r.minutiOrdinari()));
        TabellaConsuntivo.colonna(straordinarie, r -> TabellaConsuntivo.ore(r.minutiStraordinario()));
        TabellaConsuntivo.colonna(oreFerie, r -> TabellaConsuntivo.ore(r.ferie().minutiFerie()));
        TabellaConsuntivo.colonna(orePermessi, r -> TabellaConsuntivo.ore(r.ferie().minutiPermesso()));
        TabellaConsuntivo.colonna(pagaFerie, r -> euro(r.ferie().paga()));
        TabellaConsuntivo.colonna(inps, r -> euro(Tassazione.mensili(r.retribuzione()).inps()));
        TabellaConsuntivo.colonna(irpef, r -> euro(Tassazione.mensili(r.retribuzione()).irpef()));
        TabellaConsuntivo.colonna(bonus, r -> euro(Tassazione.mensili(r.retribuzione()).bonus()));
        TabellaConsuntivo.colonna(netto, r -> euro(Tassazione.mensili(r.retribuzione()).netto()));
        TabellaConsuntivo.colonna(saldoFerie, r -> TabellaConsuntivo.ore(r.ferie().saldoFerie()));
        TabellaConsuntivo.colonna(saldoPermessi, r -> TabellaConsuntivo.ore(r.ferie().saldoPermessi()));
        TabellaConsuntivo.colonna(pagaOrdinaria, r -> euro(r.retribuzioneOrdinaria()));
        TabellaConsuntivo.colonna(pagaStraordinaria, r -> euro(r.retribuzioneStraordinario()));
        TabellaConsuntivo.colonna(paga, r -> euro(r.retribuzione()));
        mese.valueProperty().addListener((o, prima, scelto) -> onAggiorna());
        onAggiorna();
    }

    @FXML private void onAggiorna() {
        tabella.getItems().clear();
        totale.setText("");
        mostrato = null;
        esporta.setDisable(true);
        try {
            YearMonth scelto = mese.getValue();
            var righe = servizio.riepilogoMensile(utente, scelto);
            tabella.getItems().setAll(righe);
            mostrato = scelto;
            esporta.setDisable(righe.isEmpty());
            totale.setText("Totale lordo: " + euro(righe.stream().map(ConsuntivoDipendente::retribuzione)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)) + "   ·   Totale netto stimato: "
                    + euro(righe.stream().map(r -> Tassazione.mensili(r.retribuzione()).netto())
                    .reduce(BigDecimal.ZERO, BigDecimal::add)));
            String avviso = TabellaConsuntivo.avvisoContratti(righe);
            TabellaConsuntivo.esito(messaggio, !avviso.isEmpty() ? avviso : servizio.concluso(scelto)
                    ? "Mese concluso: il resoconto è definitivo."
                    : "Mese non ancora concluso: importi provvisori sui turni già terminati.", !avviso.isEmpty());
        } catch (SQLException e) {
            TabellaConsuntivo.esito(messaggio,
                    "Impossibile leggere il riepilogo. Controlla che il database sia acceso.", true);
        } catch (RuntimeException e) {
            TabellaConsuntivo.esito(messaggio, e.getMessage(), true);
        }
    }

    @FXML private void onEsporta() {
        if (mostrato == null) return;
        var scelta = new FileChooser();
        scelta.setTitle("Resoconto per il consulente del lavoro");
        scelta.getExtensionFilters().add(new FileChooser.ExtensionFilter("Cartella di lavoro Excel", "*.xlsx"));
        scelta.setInitialFileName("resoconto-" + mostrato + (servizio.concluso(mostrato) ? "" : "-provvisorio") + ".xlsx");
        var file = scelta.showSaveDialog(esporta.getScene().getWindow());
        if (file != null) esporta(file.toPath());
    }

    /** Separato dalla finestra di scelta del file per poterlo provare. */
    void esporta(Path file) {
        try {
            // Si rilegge dal database: il file riporta i dati del momento in cui viene salvato.
            List<ConsuntivoDipendente> righe = servizio.riepilogoMensile(utente, mostrato);
            ResocontoConsulente.salva(file,
                    ResocontoConsulente.excel(mostrato, righe, servizio.concluso(mostrato)));
            TabellaConsuntivo.esito(messaggio, "Resoconto salvato in " + file, false);
        } catch (IOException e) {
            TabellaConsuntivo.esito(messaggio,
                    "Impossibile salvare il file. Controlla che non sia aperto in un altro programma.", true);
        } catch (SQLException e) {
            TabellaConsuntivo.esito(messaggio, "Impossibile leggere i dati. Controlla che il database sia acceso.", true);
        }
    }

    private static String euro(BigDecimal valore) {
        return ResocontoConsulente.importo(valore) + " €";
    }
}
