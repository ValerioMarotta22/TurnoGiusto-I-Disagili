package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.OrarioServizio;
import it.disagili.turnogiusto.model.OrariTurni;
import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Servizio;
import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.repository.PianoRepository;
import it.disagili.turnogiusto.service.GenerazioneTurniService;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableCell;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableRow;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import javafx.util.converter.LocalDateStringConverter;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

/** Genera e mostra la bozza con gli orari fissi dei servizi, mantenendo reattiva la schermata. */
public class GenerazioneTurniController {
    private static final DateTimeFormatter GIORNO = DateTimeFormatter.ofPattern("EEE dd/MM", Locale.ITALIAN);
    private static final DateTimeFormatter GIORNO_COMPLETO = DateTimeFormatter.ofPattern("EEEE dd/MM", Locale.ITALIAN);
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ITALIAN);
    private static final PseudoClass GIORNO_PIANO = PseudoClass.getPseudoClass("giorno-piano");
    private static final PseudoClass SERVIZIO_PIANO = PseudoClass.getPseudoClass("servizio-piano");

    @FXML private VBox impostazioni;
    @FXML private DatePicker settimana;
    @FXML private Label orarioPranzo;
    @FXML private Label orarioCena;
    @FXML private FlowPane festivi;
    @FXML private TreeTableView<RigaPiano> tabella;
    @FXML private TreeTableColumn<RigaPiano, String> orarioColonna;
    @FXML private TreeTableColumn<RigaPiano, String> ruoloColonna;
    @FXML private TreeTableColumn<RigaPiano, String> assegnatiColonna;
    @FXML private TreeTableColumn<RigaPiano, Integer> richiestiColonna;
    @FXML private TreeTableColumn<RigaPiano, Integer> scopertiColonna;
    @FXML private Label messaggio;
    @FXML private ScrollPane avvisoCopertura;
    @FXML private Label dettagliCopertura;
    @FXML private Button salvaBozza;
    @FXML private Button visualizzaCaposala;
    @FXML private Label riepilogoCaposala;

    private void aggiornaRiepilogoCaposala() {
        visualizzaCaposala.setDisable(bozza == null);
        String testo = "";
        if (bozza != null) {
            boolean mancanti = bozza.turni().stream().anyMatch(t -> bozza.caposala().stream().noneMatch(a ->
                    a.giorno().equals(t.inizio().toLocalDate()) && a.servizio() == t.servizio()));
            boolean proposti = bozza.caposala().stream().anyMatch(a -> !a.confermato());
            if (mancanti && proposti) testo = "I caposala proposti devono essere confermati; alcuni servizi sono senza caposala.";
            else if (mancanti) testo = "Alcuni servizi sono senza caposala: consulta Visualizza caposala.";
            else if (proposti) testo = "I caposala proposti devono essere confermati.";
        }
        riepilogoCaposala.setText(testo);
        riepilogoCaposala.setVisible(!testo.isEmpty());
        riepilogoCaposala.setManaged(!testo.isEmpty());
    }

    @FXML private void onVisualizzaCaposala() {
        if (bozza == null) return;
        try {
            var loader = new javafx.fxml.FXMLLoader(getClass().getResource("caposala-piano-view.fxml"));
            loader.setControllerFactory(tipo -> new CaposalaPianoController(bozza, nomiDipendenti, aggiornata -> {
                // La finestra modifica la stessa bozza che verra eventualmente salvata.
                bozza = aggiornata;
                aggiornaRiepilogoCaposala();
            }));
            javafx.scene.Parent contenuto = loader.load();
            var finestra = new javafx.stage.Stage();
            finestra.setTitle("Caposala del piano");
            finestra.initOwner(tabella.getScene().getWindow());
            finestra.initModality(javafx.stage.Modality.WINDOW_MODAL);
            finestra.setScene(new javafx.scene.Scene(contenuto));
            // La verifica deve terminare prima di tornare al generatore:
            // impedisce che una risposta tardiva sovrascriva una bozza appena rigenerata.
            CaposalaPianoController controller = loader.getController();
            finestra.setOnCloseRequest(evento -> {
                if (controller.verificaInCorso()) evento.consume();
            });
            finestra.showAndWait();
        } catch (java.io.IOException e) {
            mostraMessaggio("Impossibile aprire la tabella dei caposala.", true);
        }
    }

    private final GenerazioneTurniService servizio;
    private final PianoRepository piani;          // per salvare la bozza (US06B la rilegge in "Modifica piano")
    private Map<Integer, String> nomiDipendenti = Map.of();

    // L'ultima bozza generata e i festivi usati per generarla: si salvano insieme.
    private PianoSettimanale bozza;
    private Set<LocalDate> festiviBozza = Set.of();
    // Prima di sostituire un piano gia' salvato si chiede conferma. Nei test si puo' sostituire.
    private BooleanSupplier confermaSovrascrittura = this::chiediConfermaSovrascrittura;

    public GenerazioneTurniController() {
        // Con i controlli di US07 collegati: senza, il generatore ignorerebbe riposi, doppi servizi e monte ore.
        this(GenerazioneTurniService.conVincoli());
    }

    GenerazioneTurniController(GenerazioneTurniService servizio) {
        this(servizio, new PianoRepository());
    }

    GenerazioneTurniController(GenerazioneTurniService servizio, PianoRepository piani) {
        this.servizio = servizio;
        this.piani = piani;
    }

    void impostaConfermaSovrascrittura(BooleanSupplier conferma) {
        this.confermaSovrascrittura = conferma;
    }

    @FXML
    private void initialize() {
        settimana.setConverter(new LocalDateStringConverter(DATA, DATA));
        settimana.setDayCellFactory(calendario -> new DateCell() {
            @Override
            public void updateItem(LocalDate data, boolean vuota) {
                super.updateItem(data, vuota);
                // La generazione parte sempre da un lunedì.
                setDisable(vuota || data == null || data.getDayOfWeek() != DayOfWeek.MONDAY);
            }
        });
        settimana.setValue(LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
        // Le etichette dei festivi seguono le date della settimana selezionata.
        settimana.valueProperty().addListener((osservabile, prima, dopo) -> cambiaSettimana(dopo));
        cambiaSettimana(settimana.getValue());
        orarioPranzo.setText(riepilogoOrari(Servizio.PRANZO));
        orarioCena.setText(riepilogoOrari(Servizio.CENA));
        configuraTabella();
    }

    /** Giorni e servizi si aprono da tutta la riga, mantenendo frecce e navigazione da tastiera. */
    private void configuraTabella() {
        tabella.setTreeColumn(orarioColonna);
        orarioColonna.setCellValueFactory(cella -> new ReadOnlyStringWrapper(cella.getValue().getValue().testo()));
        configuraColonnaTurno(ruoloColonna, turno -> turno.ruolo().toString());
        configuraColonnaTurno(assegnatiColonna, this::testoAssegnati);
        configuraColonnaTurno(richiestiColonna, Turno::postiRichiesti);
        configuraColonnaTurno(scopertiColonna, Turno::postiScoperti);
        tabella.setRowFactory(vista -> new TreeTableRow<>() {
            {
                addEventFilter(MouseEvent.MOUSE_PRESSED, evento -> {
                    TreeItem<RigaPiano> voce = getTreeItem();
                    if (evento.getButton() == MouseButton.PRIMARY && !isEmpty()
                            && voce != null && !voce.isLeaf()) {
                        vista.requestFocus();
                        vista.getSelectionModel().select(voce);
                        vista.getFocusModel().focus(getIndex());
                        voce.setExpanded(!voce.isExpanded());
                        // Intercetta anche la freccia e il doppio clic prima del comportamento nativo.
                        evento.consume();
                    }
                });
            }

            @Override
            protected void updateItem(RigaPiano riga, boolean vuota) {
                super.updateItem(riga, vuota);
                TreeItem<RigaPiano> voce = getTreeItem();
                boolean intestazione = !vuota && voce != null && !voce.isLeaf();
                boolean giorno = intestazione && voce.getParent() == tabella.getRoot();
                // Azzera entrambi gli stati quando JavaFX riutilizza una riga per un turno.
                pseudoClassStateChanged(GIORNO_PIANO, giorno);
                pseudoClassStateChanged(SERVIZIO_PIANO, intestazione && !giorno);
            }
        });
        scopertiColonna.setCellFactory(colonna -> new TreeTableCell<>() {
            @Override
            protected void updateItem(Integer valore, boolean vuota) {
                super.updateItem(valore, vuota);
                if (vuota || valore == null) {
                    // JavaFX riutilizza le celle mentre si scorre la tabella.
                    setText(null);
                    setStyle("");
                    return;
                }
                String sfondo = valore > 0 ? "#FBE7E6" : "#E7F3E8";
                setText(valore.toString());
                setStyle("-fx-alignment: CENTER; -fx-background-color: " + sfondo + "; -fx-text-fill: #243746;");
            }
        });
        assegnatiColonna.setCellFactory(colonna -> new TreeTableCell<>() {
            private final javafx.scene.layout.FlowPane elenco = new javafx.scene.layout.FlowPane(4, 3);

            {
                // I nomi vanno a capo nelle righe che hanno molte assegnazioni.
                elenco.prefWrapLengthProperty().bind(colonna.widthProperty().subtract(20));
            }

            @Override
            protected void updateItem(String testo, boolean vuota) {
                super.updateItem(testo, vuota);
                elenco.getChildren().clear();
                var riga = getTreeTableRow() == null ? null : getTreeTableRow().getItem();
                if (!vuota && riga != null && riga.turno() != null && !riga.turno().assegnazioni().isEmpty()) {
                    var turno = riga.turno();
                    for (var a : turno.assegnazioni()) {
                        var nome = new Label(nomiDipendenti.getOrDefault(a.dipendenteId(), "ID " + a.dipendenteId()));
                        // Nome giallo per l'ID incaricato in questo preciso servizio.
                        if (bozza != null && bozza.caposala().stream().anyMatch(c -> c.confermato()
                                && c.dipendenteId() == a.dipendenteId() && c.servizio() == turno.servizio()
                                && c.giorno().equals(turno.inizio().toLocalDate()))) {
                            nome.setStyle("-fx-text-fill: #fbc02d;");
                        }
                        elenco.getChildren().add(nome);
                    }
                } else elenco.getChildren().add(new Label(testo));
                setGraphic(vuota || testo == null ? null : elenco);
            }
        });
    }

    /** Le colonne di dettaglio contengono valori soltanto nelle righe dei turni. */
    private <T> void configuraColonnaTurno(TreeTableColumn<RigaPiano, T> colonna, Function<Turno, T> valore) {
        colonna.setCellValueFactory(cella -> {
            Turno turno = cella.getValue().getValue().turno();
            return turno == null ? null : new ReadOnlyObjectWrapper<>(valore.apply(turno));
        });
    }

    private String testoServizio(Servizio servizio) {
        // L'intestazione raggruppa ruoli con orari diversi: gli intervalli effettivi
        // rimangono visibili nelle righe dei singoli turni.
        return servizio.toString();
    }

    private String riepilogoOrari(Servizio servizio) {
        StringBuilder testo = new StringBuilder(servizio.toString());
        for (Ruolo ruolo : Ruolo.values()) {
            OrarioServizio orario = OrariTurni.per(ruolo, servizio);
            testo.append("\n").append(ruolo).append(": ").append(orario.inizio())
                    .append(" – ").append(orario.fine());
            if (orario.fine().isBefore(orario.inizio())) testo.append(" (giorno dopo)");
        }
        return testo.toString();
    }

    /** Quando cambia la settimana, le scelte dei festivi della precedente vengono azzerate. */
    private void cambiaSettimana(LocalDate lunedi) {
        festivi.getChildren().clear();
        // La bozza mostrata era di un'altra settimana: non si puo' piu' salvare.
        bozza = null;
        aggiornaRiepilogoCaposala();
        avvisoCopertura.setVisible(false);
        avvisoCopertura.setManaged(false);
        if (salvaBozza != null) salvaBozza.setDisable(true);
        if (lunedi == null || lunedi.getDayOfWeek() != DayOfWeek.MONDAY) {
            return;
        }
        for (int indice = 0; indice < 7; indice++) {
            LocalDate giorno = lunedi.plusDays(indice);
            CheckBox scelta = new CheckBox(GIORNO.format(giorno));
            scelta.setUserData(giorno);
            festivi.getChildren().add(scelta);
        }
    }

    /** Legge i campi sul thread JavaFX. Solo il service legge il database in background. */
    @FXML
    private void onGenera() {
        LocalDate lunedi;
        try {
            lunedi = settimana.getValue();
            PianoSettimanale.verificaInizioSettimana(lunedi);
        } catch (IllegalArgumentException errore) {
            mostraMessaggio(errore.getMessage(), true);
            return;
        }
        Set<LocalDate> giorniFestivi = leggiFestivi();
        impostazioni.setDisable(true);
        mostraMessaggio("Generazione in corso…", false);

        Task<GenerazioneTurniService.Esito> lavoro = new Task<>() {
            @Override
            protected GenerazioneTurniService.Esito call() throws SQLException {
                // Anche i riposi ai confini della settimana contano per copertura e assunzioni.
                return servizio.generaPerRuolo(lunedi, giorniFestivi, piani.trovaConfinanti(lunedi));
            }
        };
        lavoro.setOnSucceeded(evento -> {
            bozza = lavoro.getValue().piano();
            festiviBozza = Set.copyOf(giorniFestivi);
            salvaBozza.setDisable(false);
            mostraPiano(lavoro.getValue());
            aggiornaRiepilogoCaposala();
            impostazioni.setDisable(false);
        });
        lavoro.setOnFailed(evento -> {
            impostazioni.setDisable(false);
            Throwable errore = lavoro.getException();
            String testo = errore instanceof SQLException
                    ? "Lettura del database non riuscita. Controlla MySQL in Docker e riprova."
                    : "Generazione non riuscita. " + errore.getMessage();
            if (tabella.getRoot() != null) {
                testo += " La tabella mostra l'ultima bozza generata.";
            }
            mostraMessaggio(testo, true);
        });
        Thread thread = new Thread(lavoro, "generazione-turni");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Salva l'ultima bozza INSIEME ai festivi spuntati: in "Turni - Modifica piano" si ritrovano
     * il piano e le stesse spunte. Se la settimana ha gia' un piano salvato chiede conferma.
     */
    @FXML
    private void onSalvaBozza() {
        if (bozza == null) {
            return;
        }
        // Il repository salva anche gli incarichi nella transazione del piano.
        try {
            if (piani.trova(bozza.inizioSettimana()).isPresent() && !confermaSovrascrittura.getAsBoolean()) {
                mostraMessaggio("Salvataggio annullato: il piano già salvato non è stato toccato.", false);
                return;
            }
            piani.salva(bozza, festiviBozza);
            mostraMessaggio("Bozza salvata con i festivi scelti. La trovi in Turni → Modifica piano.", false);
        } catch (SQLException errore) {
            mostraMessaggio("Salvataggio non riuscito. Controlla MySQL in Docker e riprova.", true);
        }
    }

    private boolean chiediConfermaSovrascrittura() {
        Alert avviso = new Alert(Alert.AlertType.CONFIRMATION,
                "Per questa settimana c'è già un piano salvato. Vuoi sostituirlo con la nuova bozza?",
                ButtonType.OK, ButtonType.CANCEL);
        avviso.setHeaderText("Sostituire il piano salvato?");
        return avviso.showAndWait().filter(bottone -> bottone == ButtonType.OK).isPresent();
    }

    private Set<LocalDate> leggiFestivi() {
        Set<LocalDate> selezionati = new HashSet<>();
        for (var nodo : festivi.getChildren()) {
            CheckBox scelta = (CheckBox) nodo;
            if (scelta.isSelected()) {
                selezionati.add((LocalDate) scelta.getUserData());
            }
        }
        return selezionati;
    }

    private void mostraPiano(GenerazioneTurniService.Esito esito) {
        nomiDipendenti = esito.nomiDipendenti();
        PianoSettimanale piano = esito.piano();
        mostraGiorni(piano);
        mostraCopertura(esito);
        int assegnati = piano.turni().stream().mapToInt(turno -> turno.assegnazioni().size()).sum();
        String testo = "Bozza dal " + piano.inizioSettimana().format(DATA)
                + " al " + piano.inizioSettimana().plusDays(6).format(DATA)
                + ". Posti assegnati: " + assegnati + ". Posti scoperti: " + piano.postiScoperti() + ".";
        if (!esito.controlloEseguito()) {
            testo += " Monte ore e riposi da verificare.";
        } else if (!esito.violazioni().isEmpty()) {
            // I dettagli US22 sono nella finestra dedicata, qui resta un solo riepilogo.
            testo += " " + String.join(". ", esito.violazioni().stream()
                    .map(this::conNome).toList());
        }
        mostraMessaggio(testo, !esito.violazioni().isEmpty());
    }

    /** L'avviso resta separato dall'esito del salvataggio, cosi la carenza rimane visibile. */
    private void mostraCopertura(GenerazioneTurniService.Esito esito) {
        boolean incompleto = esito.piano().postiScoperti() > 0;
        avvisoCopertura.setVisible(incompleto);
        avvisoCopertura.setManaged(incompleto);
        if (!incompleto) { dettagliCopertura.setText(""); return; }
        String testo;
        if (!esito.assunzioni().isEmpty()) {
            testo = "Copertura impossibile con l'organico disponibile: nessuna combinazione copre tutti i turni rispettando i vincoli."
                    + "\nAssunzioni minime per questa settimana:";
            for (var assunzione : esito.assunzioni()) testo += "\n• " + assunzione.descrizione();
            testo += "\nLa simulazione prevede nuovi assunti disponibili nei servizi necessari e una possibile redistribuzione dei turni."
                    + " A parità di persone, è scelta la combinazione con meno ore contrattuali.";
        } else {
            testo = "Copertura incompleta: la bozza resta visibile con i posti scoperti."
                    + (esito.problemiCopertura().isEmpty() ? " Analisi delle assunzioni non disponibile con questi controlli." : "");
        }
        for (String problema : esito.problemiCopertura()) testo += "\n" + problema;
        dettagliCopertura.setText(testo);
    }

    /** I controlli scrivono "Dipendente 12: motivo": qui l'id diventa il nome, come nella modifica del piano. */
    private String conNome(String violazione) {
        Matcher prefisso = VerificatoreVincoliUS07.PREFISSO_DIPENDENTE.matcher(violazione);
        if (prefisso.find()) {
            String nome = nomiDipendenti.get(Integer.parseInt(prefisso.group(1)));
            if (nome != null) {
                return nome + ": " + violazione.substring(prefisso.end());
            }
        }
        return violazione;
    }

    /** Raggruppa per data di inizio e poi per servizio. I gruppi con turni partono aperti. */
    private void mostraGiorni(PianoSettimanale piano) {
        TreeItem<RigaPiano> radice = new TreeItem<>();
        for (int indice = 0; indice < 7; indice++) {
            LocalDate giorno = piano.inizioSettimana().plusDays(indice);
            List<Turno> turniDelGiorno = piano.turni().stream()
                    .filter(turno -> turno.inizio().toLocalDate().equals(giorno)).toList();
            TreeItem<RigaPiano> gruppo = new TreeItem<>(new RigaPiano(giorno, giorno.format(GIORNO_COMPLETO), null));
            if (turniDelGiorno.isEmpty()) {
                gruppo.getChildren().add(new TreeItem<>(new RigaPiano(giorno, "Nessun servizio previsto.", null)));
            }
            for (Servizio servizio : Servizio.values()) {
                gruppo.getChildren().add(creaGruppoServizio(giorno, servizio, turniDelGiorno));
            }
            gruppo.setExpanded(!turniDelGiorno.isEmpty());
            radice.getChildren().add(gruppo);
        }
        radice.setExpanded(true);
        tabella.setRoot(radice);
    }

    /** Anche un servizio senza turni si può aprire, perché contiene un messaggio. */
    private TreeItem<RigaPiano> creaGruppoServizio(LocalDate giorno, Servizio servizio, List<Turno> turniDelGiorno) {
        TreeItem<RigaPiano> gruppo = new TreeItem<>(new RigaPiano(giorno, testoServizio(servizio), null));
        for (Turno turno : turniDelGiorno) {
            if (turno.servizio() == servizio) {
                gruppo.getChildren().add(new TreeItem<>(new RigaPiano(giorno, testoOrario(turno), turno)));
            }
        }
        if (gruppo.isLeaf()) {
            gruppo.getChildren().add(new TreeItem<>(new RigaPiano(giorno, "Servizio non previsto.", null)));
        } else {
            gruppo.setExpanded(true);
        }
        return gruppo;
    }

    private String testoOrario(Turno turno) {
        LocalDateTime inizio = turno.inizio();
        LocalDateTime fine = turno.fine();
        String giornoFine = inizio.toLocalDate().equals(fine.toLocalDate()) ? "" : fine.format(GIORNO) + " ";
        return inizio.toLocalTime() + " – " + giornoFine + fine.toLocalTime();
    }

    private String testoAssegnati(Turno turno) {
        if (turno.assegnazioni().isEmpty()) {
            return "Nessuno";
        }
        return turno.assegnazioni().stream()
                .map(assegnazione -> nomiDipendenti.getOrDefault(assegnazione.dipendenteId(), "ID " + assegnazione.dipendenteId()))
                .collect(Collectors.joining(", "));
    }

    private void mostraMessaggio(String testo, boolean errore) {
        messaggio.setText(testo);
        messaggio.getStyleClass().remove("errore");
        if (errore) {
            messaggio.getStyleClass().add("errore");
        }
    }

    /** Le intestazioni e gli avvisi hanno solo testo. Le righe di dettaglio contengono anche il turno. */
    record RigaPiano(LocalDate giorno, String testo, Turno turno) {
    }
}
