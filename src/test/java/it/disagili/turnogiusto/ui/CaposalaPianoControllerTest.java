package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** FXML e controlli reali, lettura dei dipendenti in memoria. */
@ExtendWith(JavaFxTestSupport.class)
class CaposalaPianoControllerTest {
    @Test
    void modificaSingolaConfermaSoloIlServizioSelezionato() throws Exception {
        var giorno = LocalDate.of(2026, 11, 30);
        var inizio = giorno.atTime(11, 30);
        var fine = giorno.atTime(16, 0);
        var pranzo = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine, 2,
                List.of(new AssegnazioneTurno(5, inizio, fine), new AssegnazioneTurno(6, inizio, fine)));
        var cena = new Turno(Servizio.CENA, Ruolo.CAMERIERE, giorno.atTime(18, 0), giorno.plusDays(1).atTime(0, 30),
                1, List.of(new AssegnazioneTurno(5, giorno.atTime(18, 0), giorno.plusDays(1).atTime(0, 30))));
        var incaricoCena = new AssegnazioneCaposala(giorno, Servizio.CENA, 5, false);
        var piano = new PianoSettimanale(giorno, List.of(pranzo, cena), List.of(
                new AssegnazioneCaposala(giorno, Servizio.PRANZO, 5, true), incaricoCena));
        var persone = List.of(5, 6, 7).stream().map(id -> new Dipendente(id, "Persona", "" + id, Ruolo.CAMERIERE,
                new Contratto(id, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, giorno))).toList();
        var risultato = new AtomicReference<PianoSettimanale>();
        var caricati = new CountDownLatch(1);
        var confermati = new CountDownLatch(1);
        SessioneUtente.accedi(new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false));
        try {
            var loader = suJavaFx(() -> {
                var fxml = new FXMLLoader(getClass().getResource("caposala-piano-view.fxml"));
                var controller = new CaposalaPianoController(piano, Map.of(5, "Persona 5"), risultato::set, data -> persone, () -> List.of());
                controller.abilitaModificaSingola();
                fxml.setControllerFactory(t -> controller);
                fxml.load();
                assertTrue(((Button) fxml.getNamespace().get("confermaTutti")).isVisible());
                ((Label) fxml.getNamespace().get("messaggio")).textProperty().addListener((o, a, b) -> {
                    if (b.startsWith("Scegli il caposala")) caricati.countDown();
                    if (b.startsWith("Caposala confermato solo")) confermati.countDown();
                });
                ((TableView<?>) fxml.getNamespace().get("tabella")).getSelectionModel().selectFirst();
                return fxml;
            });
            assertTrue(caricati.await(10, TimeUnit.SECONDS));
            suJavaFx(() -> {
                @SuppressWarnings("unchecked")
                var scelta = (ComboBox<Dipendente>) loader.getNamespace().get("candidato");
                assertEquals(List.of(5, 6), scelta.getItems().stream().map(Dipendente::getId).toList());
                scelta.getSelectionModel().select(1);
                assertNull(risultato.get()); // La sola selezione non modifica la bozza.
                ((Button) loader.getNamespace().get("confermaSingolo")).fire();
                return null;
            });
            assertTrue(confermati.await(10, TimeUnit.SECONDS));
            assertTrue(risultato.get().caposala().contains(new AssegnazioneCaposala(giorno, Servizio.PRANZO, 6, true)));
            assertTrue(risultato.get().caposala().contains(incaricoCena));
            assertEquals(piano.turni(), risultato.get().turni());
            assertEquals(5, piano.caposala().getFirst().dipendenteId());
            // In modifica sono disponibili entrambe le azioni: dopo la conferma
            // del pranzo, quella collettiva conferma anche la cena rimasta proposta.
            var tuttiConfermati = new CountDownLatch(1);
            suJavaFx(() -> {
                ((Label) loader.getNamespace().get("messaggio")).textProperty().addListener((o, a, b) -> {
                    if (b.startsWith("Caposala confermati")) tuttiConfermati.countDown();
                });
                ((Button) loader.getNamespace().get("confermaTutti")).fire();
                return null;
            });
            assertTrue(tuttiConfermati.await(10, TimeUnit.SECONDS));
            assertTrue(risultato.get().caposala().stream().allMatch(AssegnazioneCaposala::confermato));
            assertTrue(risultato.get().caposala().contains(new AssegnazioneCaposala(giorno, Servizio.PRANZO, 6, true)));
        } finally { SessioneUtente.esci(); }
    }
    @Test
    void caposalaAssenteEvidenziatoEPropostiSoloIColleghiPresenti() throws Exception {
        var giorno = LocalDate.of(2026, 11, 30);
        var inizio = giorno.atTime(18, 0);
        var fine = giorno.plusDays(1).atTime(0, 30);
        var turno = new Turno(Servizio.CENA, Ruolo.CAMERIERE, inizio, fine, 2,
                List.of(new AssegnazioneTurno(5, inizio, fine), new AssegnazioneTurno(6, inizio, fine)));
        var piano = new PianoSettimanale(giorno, List.of(turno),
                List.of(new AssegnazioneCaposala(giorno, Servizio.CENA, 5, true)));
        var persone = List.of(5, 6).stream().map(id -> new Dipendente(id, "Persona", "" + id, Ruolo.CAMERIERE,
                new Contratto(id, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, giorno))).toList();
        var ferie = new Assenza(5, giorno.atStartOfDay(), giorno.plusDays(1).atStartOfDay(), TipoAssenza.FERIE, 1);
        var caricati = new CountDownLatch(1);
        SessioneUtente.accedi(new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false));
        try {
            var loader = suJavaFx(() -> {
                var fxml = new FXMLLoader(getClass().getResource("caposala-piano-view.fxml"));
                var controller = new CaposalaPianoController(piano, Map.of(5, "Persona 5"), p -> { },
                        data -> persone, () -> List.of(ferie));
                controller.abilitaModificaSingola();
                fxml.setControllerFactory(t -> controller);
                fxml.load();
                @SuppressWarnings("unchecked")
                TableView<CaposalaPianoController.Riga> tabella =
                        (TableView<CaposalaPianoController.Riga>) fxml.getNamespace().get("tabella");
                assertEquals("Assente: da sostituire", tabella.getItems().getFirst().stato());
                assertTrue(tabella.getItems().getFirst().evidenzia());
                ((Label) fxml.getNamespace().get("messaggio")).textProperty().addListener((o, a, b) -> {
                    if (b.startsWith("Scegli il caposala")) caricati.countDown();
                });
                tabella.getSelectionModel().selectFirst();
                return fxml;
            });
            assertTrue(caricati.await(10, TimeUnit.SECONDS));
            suJavaFx(() -> {
                @SuppressWarnings("unchecked")
                var scelta = (ComboBox<Dipendente>) loader.getNamespace().get("candidato");
                assertEquals(List.of(6), scelta.getItems().stream().map(Dipendente::getId).toList());
                return null;
            });
        } finally { SessioneUtente.esci(); }
    }

    @Test
    void tabellaConfermaLaStessaBozzaEAggiornaStatoEColore() throws Exception {
        var giorno = LocalDate.of(2026, 11, 30);
        var inizio = giorno.atTime(18, 0);
        var fine = giorno.plusDays(1).atTime(0, 30);
        var turno = new Turno(Servizio.CENA, Ruolo.CAMERIERE, inizio, fine, 1,
                List.of(new AssegnazioneTurno(5, inizio, fine)));
        var piano = new PianoSettimanale(giorno, List.of(turno),
                List.of(new AssegnazioneCaposala(giorno, Servizio.CENA, 5, false)));
        var persona = new Dipendente(5, "Anna", "Rossi", Ruolo.CAMERIERE,
                new Contratto(5, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, giorno));
        var risultato = new AtomicReference<PianoSettimanale>();
        var pronto = new CountDownLatch(1);
        SessioneUtente.accedi(new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false));
        try {
            var loader = suJavaFx(() -> {
                var fxml = new FXMLLoader(getClass().getResource("caposala-piano-view.fxml"));
                var controller = new CaposalaPianoController(piano, Map.of(5, "Anna Rossi"),
                        risultato::set, data -> List.of(persona), () -> List.of());
                controller.abilitaModificaSingola();
                fxml.setControllerFactory(t -> controller);
                Parent radice = fxml.load();
                new Scene(radice, 800, 550);
                radice.applyCss(); radice.layout();
                @SuppressWarnings("unchecked")
                TableView<CaposalaPianoController.Riga> tabella = (TableView<CaposalaPianoController.Riga>) fxml.getNamespace().get("tabella");
                assertEquals(1, tabella.getItems().size());
                assertEquals("Da confermare", tabella.getItems().getFirst().stato());
                assertTrue(radice.lookupAll(".table-cell").stream().anyMatch(n ->
                        n instanceof TableCell<?, ?> c && "Anna Rossi".equals(c.getText()) && c.getStyle().contains("#b42318")));
                ((Label) fxml.getNamespace().get("messaggio")).textProperty().addListener((o, a, b) -> {
                    if (b.startsWith("Caposala confermati")) pronto.countDown();
                });
                ((Button) fxml.getNamespace().get("confermaTutti")).fire();
                return fxml;
            });
            assertTrue(pronto.await(10, TimeUnit.SECONDS));
            assertTrue(risultato.get().caposala().getFirst().confermato());
            assertFalse(piano.caposala().getFirst().confermato());
            suJavaFx(() -> {
                @SuppressWarnings("unchecked")
                TableView<CaposalaPianoController.Riga> tabella = (TableView<CaposalaPianoController.Riga>) loader.getNamespace().get("tabella");
                assertEquals("Confermato", tabella.getItems().getFirst().stato());
                Parent radice = loader.getRoot(); radice.applyCss(); radice.layout();
                assertFalse(radice.lookupAll(".table-cell").stream().anyMatch(n -> n.getStyle().contains("#b42318")));
                assertTrue(((Button) loader.getNamespace().get("confermaTutti")).isDisabled());
                return null;
            });
        } finally { SessioneUtente.esci(); }
    }
}
