package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.RichiestaAssenzaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import java.time.*;
import java.util.*;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class GestioneRichiesteControllerTest {
    private static final Utente UTENTE = new Utente(2, "io", TipoUtente.DIPENDENTE, 7, "Io", false);
    private static final LocalDate GIORNO = LocalDate.of(2027, 2, 1);
    private final Map<Integer, RichiestaAssenza> archivio = new LinkedHashMap<>();
    private Parent vista;
    private RichiesteAssenzaController controller;
    private boolean conferma;
    private int eliminazioni;

    @BeforeEach void prepara() throws Exception {
        archivio.put(1, richiesta(1, StatoRichiestaAssenza.IN_ATTESA));
        archivio.put(2, richiesta(2, StatoRichiestaAssenza.RIFIUTATA));
        archivio.put(3, richiesta(3, StatoRichiestaAssenza.APPROVATA));
        var service = new RichiestaAssenzaService() {
            @Override public List<RichiestaAssenza> mieRichieste(Utente u) { return List.copyOf(archivio.values()); }
            @Override public int invia(Utente u, TipoAssenza tipo, LocalDateTime da, LocalDateTime a, String motivo) {
                fail("La modifica non deve inserire una seconda richiesta");
                return 0;
            }
            @Override public void modifica(Utente u, int id, LocalDateTime da, LocalDateTime a, String motivo) {
                RichiestaAssenza prima = archivio.get(id);
                if (prima.stato() == StatoRichiestaAssenza.APPROVATA) throw new IllegalStateException("Richiesta già approvata.");
                archivio.put(id, new RichiestaAssenza(id, 7, "Io", prima.tipo(), da, a, motivo, StatoRichiestaAssenza.IN_ATTESA, ""));
            }
            @Override public void elimina(Utente u, int id) { eliminazioni++; archivio.remove(id); }
        };
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/richieste-assenza-view.fxml"));
            controller = new RichiesteAssenzaController(service, UTENTE);
            controller.impostaConfermaEliminazione(() -> conferma);
            loader.setControllerFactory(c -> controller);
            vista = loader.load();
            return null;
        });
    }

    private static RichiestaAssenza richiesta(int id, StatoRichiestaAssenza stato) {
        return new RichiestaAssenza(id, 7, "Io", TipoAssenza.FERIE, GIORNO.atStartOfDay(),
                GIORNO.plusDays(2).atStartOfDay(), "Descrizione " + id, stato, "");
    }

    @SuppressWarnings("unchecked") private <T> T nodo(String id) { return (T) vista.lookup("#" + id); }
    private Button pulsante(String id) { return nodo(id); }
    private TableView<RichiestaAssenza> tabella() { return nodo("tabella"); }

    @Test void modificaDescrizioneEGiorniSullaStessaRichiestaMostrandoLaFineInclusa() throws Exception {
        suJavaFx(() -> {
            tabella().getSelectionModel().selectFirst();
            pulsante("modifica").fire();
            assertEquals("Salva modifiche", pulsante("invia").getText());
            assertEquals(GIORNO.plusDays(1), ((DatePicker) nodo("al")).getValue());
            assertTrue(((ComboBox<?>) nodo("tipo")).isDisabled());
            ((DatePicker) nodo("dal")).setValue(GIORNO.plusDays(3));
            ((DatePicker) nodo("al")).setValue(GIORNO.plusDays(4));
            ((TextArea) nodo("motivo")).setText("Nuova descrizione");
            pulsante("invia").fire();
            assertEquals(3, archivio.size());
            assertEquals(GIORNO.plusDays(3).atStartOfDay(), archivio.get(1).inizio());
            assertEquals(GIORNO.plusDays(5).atStartOfDay(), archivio.get(1).fine());
            assertEquals("Nuova descrizione", archivio.get(1).motivo());
            assertTrue(((Label) nodo("messaggio")).getText().contains("#1 modificata"));
            assertEquals("Invia richiesta", pulsante("invia").getText());
            return null;
        });
    }

    @Test void eliminaSoloDopoConfermaEMantieneLeAltreRichieste() throws Exception {
        suJavaFx(() -> {
            tabella().getSelectionModel().selectFirst();
            pulsante("elimina").fire();
            assertEquals(0, eliminazioni);
            assertEquals(3, archivio.size());
            conferma = true;
            pulsante("elimina").fire();
            assertEquals(1, eliminazioni);
            assertEquals(Set.of(2, 3), archivio.keySet());
            assertEquals(2, tabella().getItems().size());
            assertTrue(((Label) nodo("messaggio")).getText().contains("#1 eliminata"));
            return null;
        });
    }

    @Test void soloLeApprovateNonHannoAzioniDiModificaOEliminazione() throws Exception {
        suJavaFx(() -> {
            for (int indice : List.of(0, 1)) {
                tabella().getSelectionModel().select(indice);
                assertFalse(pulsante("modifica").isDisabled());
                assertFalse(pulsante("elimina").isDisabled());
            }
            tabella().getSelectionModel().select(2);
            assertTrue(pulsante("modifica").isDisabled());
            assertTrue(pulsante("elimina").isDisabled());
            return null;
        });
    }

    @Test void annullareLaModificaNonScriveEUnApprovazioneIntermediaNonMostraSuccesso() throws Exception {
        suJavaFx(() -> {
            tabella().getSelectionModel().selectFirst();
            pulsante("modifica").fire();
            ((TextArea) nodo("motivo")).setText("Non salvare");
            pulsante("annullaModifica").fire();
            assertEquals("Descrizione 1", archivio.get(1).motivo());
            assertEquals("Invia richiesta", pulsante("invia").getText());
            assertEquals(LocalDate.now(), ((DatePicker) nodo("dal")).getValue());
            assertEquals(LocalDate.now().plusDays(1), ((DatePicker) nodo("al")).getValue());
            pulsante("modifica").fire();
            archivio.put(1, richiesta(1, StatoRichiestaAssenza.APPROVATA));
            pulsante("invia").fire();
            assertEquals("Descrizione 1", archivio.get(1).motivo());
            assertTrue(((Label) nodo("messaggio")).getText().contains("già approvata"));
            return null;
        });
    }

    @Test void aprireLaModificaNonSostituisceIlPeriodoSalvatoConLeDatePredefinite() throws Exception {
        suJavaFx(() -> {
            var richiesta = new RichiestaAssenza(4, 7, "Io", TipoAssenza.FERIE,
                    GIORNO.atStartOfDay(), GIORNO.plusDays(8).atStartOfDay(), "Una settimana",
                    StatoRichiestaAssenza.IN_ATTESA, "");
            archivio.put(4, richiesta);
            pulsante("aggiorna").fire();
            tabella().getSelectionModel().selectLast();
            pulsante("modifica").fire();
            assertEquals(GIORNO, ((DatePicker) nodo("dal")).getValue());
            assertEquals(GIORNO.plusDays(7), ((DatePicker) nodo("al")).getValue());
            ((DatePicker) nodo("dal")).setValue(GIORNO.plusDays(2));
            assertEquals(GIORNO.plusDays(7), ((DatePicker) nodo("al")).getValue());
            pulsante("invia").fire();
            assertEquals(GIORNO.plusDays(8).atStartOfDay(), archivio.get(4).fine());
            return null;
        });
    }

    @Test void reinviaLaRifiutataConLoStessoIdInAttesa() throws Exception {
        suJavaFx(() -> {
            tabella().getSelectionModel().select(1);
            pulsante("modifica").fire();
            assertEquals("Reinvia richiesta", pulsante("invia").getText());
            ((DatePicker) nodo("dal")).setValue(GIORNO.plusDays(3));
            ((DatePicker) nodo("al")).setValue(GIORNO.plusDays(4));
            ((TextArea) nodo("motivo")).setText("Motivi personali");
            pulsante("invia").fire();
            assertEquals(3, archivio.size());
            assertEquals(StatoRichiestaAssenza.IN_ATTESA, archivio.get(2).stato());
            assertTrue(((Label) nodo("messaggio")).getText().contains("#2 reinviata"));
            return null;
        });
    }

    @Test void laRifiutataSiPuoEliminareDopoConferma() throws Exception {
        suJavaFx(() -> {
            tabella().getSelectionModel().select(1);
            conferma = true;
            pulsante("elimina").fire();
            assertEquals(Set.of(1, 3), archivio.keySet());
            assertTrue(((Label) nodo("messaggio")).getText().contains("#2 eliminata"));
            return null;
        });
    }

    @Test void suggerimentiCompilanoIlMotivoCheRestaModificabileAncheNelReinvio() throws Exception {
        suJavaFx(() -> {
            for (int indice : List.of(0, 1)) {
                tabella().getSelectionModel().select(indice);
                pulsante("modifica").fire();
                var contenitore = (javafx.scene.layout.FlowPane) nodo("motiviRapidi");
                assertEquals(4, contenitore.getChildren().size());
                for (var n : contenitore.getChildren()) {
                    Button suggerimento = (Button) n;
                    suggerimento.fire();
                    assertEquals(suggerimento.getText(), ((TextArea) nodo("motivo")).getText());
                }
                ((TextArea) nodo("motivo")).setText("Testo personalizzato");
                pulsante("invia").fire();
                assertEquals("Testo personalizzato", archivio.get(indice + 1).motivo());
            }
            return null;
        });
    }

    @Test void coloriDelloStatoSonoResiNellaTabellaEIComandiRestanoVisibili() throws Exception {
        suJavaFx(() -> {
            var scena = new Scene(vista, 1000, 674);
            vista.applyCss();
            vista.layout();
            Map<String, Color> attesi = Map.of("In attesa", Color.web("#fff3bf"),
                    "Rifiutata", Color.web("#f8d7da"), "Approvata", Color.web("#d1e7dd"));
            Set<String> visti = new HashSet<>();
            for (var n : vista.lookupAll(".table-cell")) {
                if (n instanceof CellaStatoRichiesta cella && cella.getText() != null && attesi.containsKey(cella.getText())) {
                    assertEquals(attesi.get(cella.getText()), cella.getBackground().getFills().getFirst().getFill());
                    visti.add(cella.getText());
                }
            }
            assertEquals(attesi.keySet(), visti);
            for (var n : vista.lookupAll(".motivo-predefinito")) {
                Button suggerimento = (Button) n;
                var bordo = suggerimento.getBorder().getStrokes().getFirst();
                assertEquals(javafx.scene.layout.BorderStrokeStyle.DASHED, bordo.getTopStyle());
                assertTrue(bordo.getRadii().getTopLeftHorizontalRadius() > 0);
            }
            assertTrue(pulsante("elimina").localToScene(pulsante("elimina").getBoundsInLocal()).getMaxY() <= scena.getHeight());
            var immagine = vista.snapshot(null, null);
            var copia = new java.awt.image.BufferedImage((int) immagine.getWidth(), (int) immagine.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < copia.getHeight(); y++) {
                for (int x = 0; x < copia.getWidth(); x++) copia.setRGB(x, y, immagine.getPixelReader().getArgb(x, y));
            }
            javax.imageio.ImageIO.write(copia, "png", new java.io.File("target/richieste-stati-colorati.png"));
            return null;
        });
    }

    @Test void riutilizzareUnaCellaNonLasciaIlColoreDelloStatoPrecedente() throws Exception {
        suJavaFx(() -> {
            var cella = new CellaStatoRichiesta();
            cella.updateItem(StatoRichiestaAssenza.IN_ATTESA, false);
            cella.updateItem(StatoRichiestaAssenza.APPROVATA, false);
            assertFalse(cella.getStyleClass().contains("richiesta-in-attesa"));
            assertEquals("Approvata", cella.getText());
            cella.updateItem(null, true);
            assertNull(cella.getText());
            assertFalse(cella.getStyleClass().contains("richiesta-approvata"));
            return null;
        });
    }
}
