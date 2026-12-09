package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.service.ConfrontoEquitaService;
import it.disagili.turnogiusto.service.ConfrontoEquitaService.Confronto;
import it.disagili.turnogiusto.service.ConfrontoEquitaService.Conteggio;
import it.disagili.turnogiusto.service.ConfrontoEquitaService.Riga;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.fxml.FXML;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.util.converter.LocalDateStringConverter;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

/** US-20: la tabella con i turni serali e nel weekend di ogni dipendente. Sola lettura. */
public class ConfrontoEquitaController {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ITALIAN);

    @FXML private DatePicker fino;
    @FXML private Spinner<Integer> settimane;
    @FXML private Label intervallo;
    @FXML private TableView<Riga> tabella;
    @FXML private TableColumn<Riga, String> nomeColonna;
    @FXML private TableColumn<Riga, String> ruoloColonna;
    @FXML private TableColumn<Riga, String> motivoColonna;
    @FXML private TableColumn<Riga, Conteggio> seraliColonna;
    @FXML private TableColumn<Riga, Conteggio> weekendColonna;
    @FXML private TableColumn<Riga, Integer> totaleColonna;
    @FXML private Label regola;
    @FXML private Label messaggio;

    private final ConfrontoEquitaService servizio;

    public ConfrontoEquitaController() {
        this(new ConfrontoEquitaService());
    }

    // Per i test: service finto.
    ConfrontoEquitaController(ConfrontoEquitaService servizio) {
        this.servizio = servizio;
    }

    @FXML
    private void initialize() {
        fino.setConverter(new LocalDateStringConverter(DATA, DATA));
        fino.setValue(LocalDate.now());
        settimane.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(
                1, ConfrontoEquitaService.SETTIMANE_MASSIME, ConfrontoEquitaService.SETTIMANE_PREDEFINITE));
        nomeColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().nome()));
        ruoloColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(ruolo(c.getValue())));
        motivoColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(motivo(c.getValue())));
        motivoColonna.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(String testo, boolean vuota) {
                super.updateItem(testo, vuota);
                getStyleClass().remove("squilibrio");
                setText(vuota ? null : testo);
                if (!vuota && testo != null && !testo.isEmpty()) {
                    getStyleClass().add("squilibrio");
                }
            }
        });
        colonnaConteggio(seraliColonna, Riga::serali);
        colonnaConteggio(weekendColonna, Riga::weekend);
        totaleColonna.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().totale()));
        regola.setText("Si confrontano i dipendenti a tempo pieno dello stesso ruolo; i part-time non entrano "
                + "nella media. Evidenziato chi la supera di oltre il " + ConfrontoEquitaService.SOGLIA_PERCENTUALE
                + "% e di almeno " + ConfrontoEquitaService.SCARTO_MINIMO + " turni. "
                + "Serale = cena; weekend = sabato e domenica. Ferie, permessi e malattia non pesano: chi è stato "
                + "assente è confrontato in proporzione alla sua presenza. Le medie sono arrotondate.");
        onConfronta(); // all'apertura si vedono subito le ultime settimane
    }

    private static void colonnaConteggio(TableColumn<Riga, Conteggio> colonna, Function<Riga, Conteggio> valore) {
        colonna.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(valore.apply(c.getValue())));
        colonna.setComparator(Comparator.comparingInt(Conteggio::turni));
        colonna.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(Conteggio conteggio, boolean vuota) {
                super.updateItem(conteggio, vuota);
                // le celle vengono riusate: lo stile va tolto prima di decidere se rimetterlo
                getStyleClass().remove("squilibrio");
                if (vuota || conteggio == null) {
                    setText(null);
                } else if (conteggio.squilibrio()) {
                    getStyleClass().add("squilibrio");
                    // la media si arrotonda all'intero solo qui: il controllo dello squilibrio usa quella esatta
                    setText(turni(conteggio.turni()) + ". Media del ruolo: " + turni(Math.round(conteggio.mediaRuolo())));
                } else {
                    setText(String.valueOf(conteggio.turni()));
                }
            }
        });
    }

    // Il part-time e' gia' fuori dal confronto: l'avviso sulle assenze serve a spiegare la media degli altri.
    private static String ruolo(Riga riga) {
        if (riga.partTime()) return riga.ruolo() + " (part-time)";
        return riga.ruolo() + (riga.conAssenze() ? " (con assenze)" : "");
    }

    /** Il perche' della segnalazione, in parole; vuoto se non c'e' niente da segnalare. */
    private static String motivo(Riga riga) {
        if (riga.serali().squilibrio() && riga.weekend().squilibrio()) return "Troppi serali e weekend";
        if (riga.serali().squilibrio()) return "Troppi serali";
        if (riga.weekend().squilibrio()) return "Troppi weekend";
        return "";
    }

    private static String turni(long quanti) {
        return quanti + (quanti == 1 ? " turno" : " turni");
    }

    @FXML
    private void onConfronta() {
        LocalDate scelto = fino.getValue() == null ? LocalDate.now() : fino.getValue();
        LocalDate lunedi = scelto.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        try {
            Confronto confronto = servizio.confronta(lunedi, settimane.getValue());
            intervallo.setText("Periodo dal " + confronto.primoGiorno().format(DATA)
                    + " al " + confronto.ultimoGiorno().format(DATA));
            tabella.getItems().setAll(confronto.righe());
            info(riassunto(confronto));
        } catch (SQLException eccezione) {
            tabella.getItems().clear();
            intervallo.setText("");
            errore("Impossibile leggere i piani. Controlla che il database sia acceso (docker compose up -d).");
        }
    }

    private static String riassunto(Confronto confronto) {
        if (confronto.settimaneConPiano() == 0) {
            return "Nel periodo scelto non c'è nessun piano salvato.";
        }
        String testo = "Settimane con un piano: " + confronto.settimaneConPiano() + " su " + confronto.settimane() + ".";
        if (!confronto.senzaPiano().isEmpty()) {
            testo += " Saltate perché senza piano: " + confronto.senzaPiano().stream()
                    .map(lunedi -> "quella del " + lunedi.format(DATA))
                    .collect(Collectors.joining(", ")) + ".";
        }
        long segnalati = confronto.righe().stream().filter(Riga::haSquilibri).count();
        if (segnalati == 0) {
            return testo + " Nessuno squilibrio.";
        }
        return testo + (segnalati == 1 ? " 1 dipendente in squilibrio." : " " + segnalati + " dipendenti in squilibrio.");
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
