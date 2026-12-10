package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import it.disagili.turnogiusto.repository.DipendenteRepository;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Consumer;

/** Revisione della stessa bozza del generatore, senza scritture sul database. */
public class CaposalaPianoController {
    record Riga(LocalDate giorno, Servizio servizio, String nome, String stato, boolean evidenzia) { }
    @FunctionalInterface interface Lettura { List<Dipendente> leggi(LocalDate giorno) throws Exception; }
    /** Ferie, permessi e malattie della settimana del piano. */
    @FunctionalInterface interface LetturaAssenze { List<Assenza> leggi() throws Exception; }
    @FXML private TableView<Riga> tabella;
    @FXML private TableColumn<Riga, String> giornoColonna, servizioColonna, nomeColonna, statoColonna;
    @FXML private Button confermaTutti;
    @FXML private Label messaggio;
    @FXML private javafx.scene.layout.HBox modificaSingola;
    @FXML private ComboBox<Dipendente> candidato;
    @FXML private Button confermaSingolo;
    private boolean modalitaModifica;
    void abilitaModificaSingola() { modalitaModifica = true; }
    private PianoSettimanale piano;
    private final Map<Integer, String> nomi;
    private final Consumer<PianoSettimanale> aggiorna;
    private final Lettura lettura;
    private final LetturaAssenze letturaAssenze;
    // Servono alla tabella; prima di ogni scelta vengono comunque rilette.
    private volatile List<Assenza> assenze = List.of();
    private boolean verificaInCorso;
    boolean verificaInCorso() { return verificaInCorso; }

    CaposalaPianoController(PianoSettimanale piano, Map<Integer, String> nomi, Consumer<PianoSettimanale> aggiorna) {
        this(piano, nomi, aggiorna, new DipendenteRepository()::trovaTutti,
                () -> new AssenzaService().trovaNelPeriodo(piano.inizioSettimana().atStartOfDay(),
                        piano.inizioSettimana().plusDays(8).atStartOfDay()));
    }
    CaposalaPianoController(PianoSettimanale piano, Map<Integer, String> nomi,
                           Consumer<PianoSettimanale> aggiorna, Lettura lettura,
                           LetturaAssenze letturaAssenze) {
        this.letturaAssenze = letturaAssenze;
        this.piano = piano;
        this.nomi = new HashMap<>(nomi);
        this.aggiorna = aggiorna;
        this.lettura = lettura;
    }
    @FXML private void initialize() {
        // In generazione gli incarichi sono gia confermati: lo stato serve solo in modifica.
        statoColonna.setVisible(modalitaModifica);
        // La conferma collettiva e disponibile anche durante la modifica del piano.
        confermaTutti.setVisible(modalitaModifica);
        confermaTutti.setManaged(modalitaModifica);
        modificaSingola.setVisible(modalitaModifica);
        modificaSingola.setManaged(modalitaModifica);
        candidato.valueProperty().addListener((o, a, b) -> confermaSingolo.setDisable(verificaInCorso || b == null));
        tabella.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            if (modalitaModifica && !verificaInCorso) caricaCandidati(b);
        });
        giornoColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().giorno().toString()));
        servizioColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().servizio().toString()));
        nomeColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().nome()));
        statoColonna.setCellValueFactory(c -> new ReadOnlyStringWrapper(c.getValue().stato()));
        nomeColonna.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(String nome, boolean vuota) {
                super.updateItem(nome, vuota);
                setText(vuota ? null : nome);
                Riga riga = getTableRow() == null ? null : getTableRow().getItem();
                // Ripulire lo stile evita nomi rossi su celle riciclate dopo la conferma.
                setStyle(!vuota && riga != null && riga.evidenzia() ? "-fx-text-fill: #b42318;" : "");
            }
        });
        // In generazione gli assenti non entrano nei turni: la lettura serve solo in modifica.
        boolean assenzeLette = true;
        if (modalitaModifica) {
            try {
                assenze = letturaAssenze.leggi();
            } catch (Exception e) {
                assenzeLette = false;
            }
        }
        mostra();
        if (!assenzeLette) messaggio.setText("Assenze non leggibili: lo stato dei caposala potrebbe non essere aggiornato.");
    }
    private void mostra() {
        var righe = new ArrayList<Riga>();
        for (int i = 0; i < 7; i++) {
            var giorno = piano.inizioSettimana().plusDays(i);
            for (Servizio servizio : Servizio.values()) {
                if (piano.turni().stream().noneMatch(t -> t.inizio().toLocalDate().equals(giorno)
                        && t.servizio() == servizio)) continue;
                var incarico = piano.caposala().stream().filter(a -> a.giorno().equals(giorno)
                        && a.servizio() == servizio).findFirst();
                righe.add(incarico.map(a -> {
                    String stato = stato(a);
                    return new Riga(giorno, servizio,
                            nomi.getOrDefault(a.dipendenteId(), "Dipendente " + a.dipendenteId()),
                            stato, !stato.equals("Confermato"));
                }).orElse(new Riga(giorno, servizio, "—", "Da assegnare", false)));
            }
        }
        tabella.getItems().setAll(righe);
        tabella.refresh();
        confermaTutti.setDisable(piano.caposala().stream().noneMatch(a -> !a.confermato()));
    }
    private String stato(AssegnazioneCaposala incarico) {
        if (modalitaModifica) {
            var regole = new CaposalaService();
            if (regole.assente(piano, incarico.giorno(), incarico.servizio(), incarico.dipendenteId(), assenze)) {
                return "Assente: da sostituire";
            }
            boolean nelTurno = piano.turni().stream()
                    .filter(t -> t.inizio().toLocalDate().equals(incarico.giorno()) && t.servizio() == incarico.servizio())
                    .flatMap(t -> t.assegnazioni().stream())
                    .anyMatch(a -> a.dipendenteId() == incarico.dipendenteId());
            if (!nelTurno) return "Non più nel turno: da sostituire";
        }
        return incarico.confermato() ? "Confermato" : "Da confermare";
    }
    @FXML private void onConfermaTutti() {
        if (!modalitaModifica || verificaInCorso) return;
        if (!Autorizzazioni.consentita(SessioneUtente.corrente().orElse(null), Funzione.MODIFICA_PIANO)) {
            messaggio.setText("Solo il titolare può confermare i caposala.");
            return;
        }
        confermaTutti.setDisable(true);
        occupato(true);
        // Rilettura fuori dal thread grafico, una volta per giorno, prima della conferma.
        var lavoro = new Task<PianoSettimanale>() {
            @Override protected PianoSettimanale call() throws Exception {
                Map<LocalDate, List<Dipendente>> dati = new HashMap<>();
                for (var turno : piano.turni()) {
                    var giorno = turno.inizio().toLocalDate();
                    if (!dati.containsKey(giorno)) dati.put(giorno, lettura.leggi(giorno));
                }
                assenze = letturaAssenze.leggi();
                return new CaposalaService().confermaTutti(piano, dati, assenze);
            }
        };
        lavoro.setOnSucceeded(e -> {
            piano = lavoro.getValue();
            aggiorna.accept(piano);
            mostra();
            candidato.getItems().clear();
            occupato(false);
            messaggio.setText("Caposala confermati nella bozza. Chiudi questa finestra e salva il piano per conservarli.");
        });
        lavoro.setOnFailed(e -> {
            mostra();
            candidato.getItems().clear();
            occupato(false);
            messaggio.setText(lavoro.getException() instanceof IllegalArgumentException
                    ? lavoro.getException().getMessage() : "Impossibile rileggere i dati. Nessuna conferma applicata; riprova.");
        });
        messaggio.setText("Verifica dei requisiti in corso…");
        var thread = new Thread(lavoro, "conferma-caposala");
        thread.setDaemon(true);
        thread.start();
    }

    private void caricaCandidati(Riga riga) {
        candidato.getItems().clear();
        confermaSingolo.setDisable(true);
        if (riga == null) return;
        // Il piano resta invariato mentre il titolare esplora le alternative.
        occupato(true);
        var lavoro = new Task<List<Dipendente>>() {
            @Override protected List<Dipendente> call() throws Exception {
                assenze = letturaAssenze.leggi();
                return new CaposalaService().candidati(piano, riga.giorno(), riga.servizio(),
                        lettura.leggi(riga.giorno()), assenze);
            }
        };
        lavoro.setOnSucceeded(e -> {
            occupato(false);
            candidato.getItems().setAll(lavoro.getValue());
            messaggio.setText(lavoro.getValue().isEmpty() ? "Nessun cameriere idoneo assegnato a questo servizio."
                    : "Scegli il caposala e conferma solo questo servizio.");
        });
        lavoro.setOnFailed(e -> { occupato(false); messaggio.setText("Impossibile leggere i candidati. Riseleziona il servizio per riprovare."); });
        avvia(lavoro);
    }

    @FXML private void onConfermaSingolo() {
        var riga = tabella.getSelectionModel().getSelectedItem();
        var scelto = candidato.getValue();
        if (!modalitaModifica || verificaInCorso || riga == null || scelto == null) return;
        if (!Autorizzazioni.consentita(SessioneUtente.corrente().orElse(null), Funzione.MODIFICA_PIANO)) {
            messaggio.setText("Solo il titolare può confermare il caposala."); return;
        }
        occupato(true);
        var lavoro = new Task<PianoSettimanale>() {
            @Override protected PianoSettimanale call() throws Exception {
                // Rilettura al clic: non confermiamo usando un contratto rimasto nel selettore.
                var persona = lettura.leggi(riga.giorno()).stream()
                        .filter(d -> d.getId() == scelto.getId()).findFirst().orElse(null);
                assenze = letturaAssenze.leggi();
                return new CaposalaService().assegna(piano, riga.giorno(), riga.servizio(), persona, assenze);
            }
        };
        lavoro.setOnSucceeded(e -> {
            piano = lavoro.getValue();
            nomi.put(scelto.getId(), scelto.getNomeCompleto());
            aggiorna.accept(piano);
            // Evita nuove letture generate dal ripopolamento della tabella.
            mostra();
            candidato.getItems().clear();
            occupato(false);
            messaggio.setText("Caposala confermato solo per " + riga.giorno() + " - " + riga.servizio()
                    + ". Gli altri incarichi restano invariati. Modifica nella bozza, non salvata.");
        });
        lavoro.setOnFailed(e -> {
            occupato(false);
            messaggio.setText(lavoro.getException() instanceof IllegalArgumentException
                    ? lavoro.getException().getMessage() : "Verifica non riuscita. Nessuna modifica applicata.");
        });
        avvia(lavoro);
    }
    private void occupato(boolean valore) {
        verificaInCorso = valore;
        tabella.setDisable(valore);
        candidato.setDisable(valore);
        confermaSingolo.setDisable(valore || candidato.getValue() == null);
    }
    private void avvia(Task<?> lavoro) {
        messaggio.setText("Verifica in corso…");
        var thread = new Thread(lavoro, "modifica-caposala");
        thread.setDaemon(true);
        thread.start();
    }
}
