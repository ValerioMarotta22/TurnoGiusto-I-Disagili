package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.ConsuntivoDipendente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.ConsuntivoService;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.util.converter.LocalDateStringConverter;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** US21: ore lavorate da ciascun dipendente nel periodo scelto. */
public class OreLavorateController {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    @FXML private DatePicker dal, al;
    @FXML private Button calcola;
    @FXML private Label messaggio, totale;
    @FXML private TableView<ConsuntivoDipendente> tabella;
    @FXML private TableColumn<ConsuntivoDipendente, String> dipendente, ruolo, turni, ordinarie, straordinarie, ore;

    private final ConsuntivoService servizio;
    private final Utente utente;

    public OreLavorateController() {
        this(new ConsuntivoService(), SessioneUtente.corrente().orElse(null));
    }

    OreLavorateController(ConsuntivoService servizio, Utente utente) {
        this.servizio = servizio;
        this.utente = utente;
    }

    @FXML private void initialize() {
        for (DatePicker data : new DatePicker[]{dal, al}) {
            data.setConverter(new LocalDateStringConverter(DATA, DATA));
        }
        dal.setValue(LocalDate.now().withDayOfMonth(1));
        al.setValue(LocalDate.now());
        TabellaConsuntivo.colonna(dipendente, ConsuntivoDipendente::nomeCompleto);
        TabellaConsuntivo.colonna(ruolo, r -> r.ruolo().toString());
        TabellaConsuntivo.colonna(turni, r -> String.valueOf(r.turni()));
        TabellaConsuntivo.colonna(ordinarie, r -> TabellaConsuntivo.ore(r.minutiOrdinari()));
        TabellaConsuntivo.colonna(straordinarie, r -> TabellaConsuntivo.ore(r.minutiStraordinario()));
        TabellaConsuntivo.colonna(ore, r -> TabellaConsuntivo.ore(r.minuti()));
        onCalcola();
    }

    @FXML private void onCalcola() {
        tabella.getItems().clear();
        totale.setText("");
        try {
            var righe = servizio.oreLavorate(utente, dal.getValue(), al.getValue());
            tabella.getItems().setAll(righe);
            totale.setText("Totale del periodo: " + TabellaConsuntivo.ore(righe.stream()
                    .mapToLong(ConsuntivoDipendente::minuti).sum()) + ", di cui straordinari "
                    + TabellaConsuntivo.ore(righe.stream().mapToLong(ConsuntivoDipendente::minutiStraordinario).sum()));
            String avviso = TabellaConsuntivo.avvisoContratti(righe);
            TabellaConsuntivo.esito(messaggio, avviso.isEmpty()
                    ? "Contano i turni del piano già terminati, tolte le ore di ferie, permesso o malattia." : avviso,
                    !avviso.isEmpty());
        } catch (SQLException e) {
            TabellaConsuntivo.esito(messaggio, "Impossibile leggere le ore. Controlla che il database sia acceso.", true);
        } catch (RuntimeException e) {
            TabellaConsuntivo.esito(messaggio, e.getMessage(), true);
        }
    }
}
