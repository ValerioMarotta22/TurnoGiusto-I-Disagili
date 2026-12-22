package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.SostituzioneService;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class SostituzioniControllerTest {
    private final LocalDate lunedi = LocalDate.of(2027, 1, 11);
    private final Utente titolare = new Utente(1, "t", TipoUtente.TITOLARE, null, "Titolare", false);
    private final PostoAssegnato cena = new PostoAssegnato(1, 1, 2, "Mario Test", Ruolo.CAMERIERE,
            Servizio.CENA, lunedi.atTime(18, 0), lunedi.plusDays(1).atTime(0, 30), 2, true, true);
    private final PostoAssegnato pranzo = new PostoAssegnato(2, 2, 3, "Ada Test", Ruolo.CUOCO,
            Servizio.PRANZO, lunedi.atTime(10, 0), lunedi.atTime(15, 30), 1, false, false);
    private final AtomicInteger salvataggi = new AtomicInteger();
    private Parent vista;

    private class Simulazione extends SostituzioneService {
        @Override public List<PostoAssegnato> elenco(Utente u, LocalDate settimana) {
            assertFalse(Platform.isFxApplicationThread());
            assertEquals(titolare, u);
            assertEquals(lunedi, settimana);
            return List.of(cena, pranzo);
        }

        @Override public Optional<PropostaSostituzione> cerca(Utente u, PostoAssegnato posto) {
            assertFalse(Platform.isFxApplicationThread());
            return Optional.of(new PropostaSostituzione(posto, 4, "Giulia Test", posto == cena ? 2100 : 0, 2400));
        }

        @Override public void conferma(Utente u, PropostaSostituzione scelta, boolean consenso) throws SQLException {
            assertFalse(Platform.isFxApplicationThread());
            assertEquals(scelta.posto() == cena, consenso);
            salvataggi.incrementAndGet();
        }
    }

    private Button pulsante(String id) { return (Button) vista.lookup("#" + id); }
    private Label testo(String id) { return (Label) vista.lookup("#" + id); }
    private TableView<?> tabella() { return (TableView<?>) vista.lookup("#tabellaSostituzioni"); }
    private CheckBox consenso() { return (CheckBox) vista.lookup("#autorizza"); }

    private void apri(SostituzioneService service) throws Exception {
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("sostituzioni-view.fxml"));
            loader.setControllerFactory(tipo -> new SostituzioniController(service, titolare));
            vista = loader.load();
            new Scene(vista, 1000, 660);
            ((DatePicker) vista.lookup("#data")).setValue(lunedi.plusDays(3));
            pulsante("carica").fire();
            return null;
        });
        attendi();
    }

    private void attendi() throws Exception {
        long fine = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < fine) {
            if (suJavaFx(() -> !pulsante("carica").isDisabled())) return;
            Thread.sleep(10);
        }
        fail("L'operazione non ha riattivato i controlli");
    }

    private void cerca(int indice) throws Exception {
        suJavaFx(() -> {
            tabella().getSelectionModel().select(indice);
            assertFalse(pulsante("cerca").isDisabled());
            pulsante("cerca").fire();
            assertTrue(pulsante("assegna").isDisabled());
            return null;
        });
        attendi();
    }

    @Test void emergenzaMostraMinutiRichiedeConsensoESalvaUnaSolaVolta() throws Exception {
        apri(new Simulazione());
        cerca(0);
        suJavaFx(() -> {
            vista.applyCss();
            vista.layout();
            assertTrue(testo("messaggio").getBoundsInParent().getMaxY() <= 660);
            assertTrue(testo("dettaglio").getText().contains("Giulia Test"));
            assertTrue(testo("ore").getText().contains("41 h 30 min"));
            assertTrue(consenso().isVisible());
            assertTrue(consenso().getText().contains("1 h 30 min"));
            assertTrue(pulsante("assegna").isDisabled());
            consenso().fire();
            assertFalse(pulsante("assegna").isDisabled());
            pulsante("assegna").fire();
            assertTrue(pulsante("assegna").isDisabled());
            pulsante("assegna").fire();
            return null;
        });
        attendi();
        suJavaFx(() -> {
            assertEquals(1, salvataggi.get());
            assertFalse(consenso().isSelected());
            assertTrue(testo("messaggio").getText().contains("Piano aggiornato"));
            assertTrue(testo("messaggio").getText().contains("caposala"));
            return null;
        });
    }

    @Test void annullaOCambiaRigaSenzaTrascinareIlConsensoSullaSostituzioneOrdinaria() throws Exception {
        apri(new Simulazione());
        cerca(0);
        suJavaFx(() -> {
            consenso().fire();
            pulsante("annulla").fire();
            assertFalse(consenso().isSelected());
            assertTrue(pulsante("assegna").isDisabled());
            return null;
        });
        cerca(0);
        suJavaFx(() -> {
            consenso().fire();
            tabella().getSelectionModel().selectLast();
            assertTrue(pulsante("assegna").isDisabled());
            assertFalse(consenso().isSelected());
            return null;
        });
        cerca(1);
        suJavaFx(() -> {
            assertEquals(0, salvataggi.get());
            assertFalse(consenso().isVisible());
            assertFalse(pulsante("assegna").isDisabled());
            pulsante("assegna").fire();
            return null;
        });
        attendi();
        assertEquals(1, salvataggi.get());
    }

    @Test void cambioDataCancellaPropostaEAutorizzazione() throws Exception {
        apri(new Simulazione());
        cerca(0);
        suJavaFx(() -> {
            consenso().fire();
            ((DatePicker) vista.lookup("#data")).setValue(lunedi.plusWeeks(1));
            assertTrue(tabella().getItems().isEmpty());
            assertFalse(consenso().isSelected());
            assertFalse(consenso().isVisible());
            assertTrue(pulsante("assegna").isDisabled());
            assertTrue(pulsante("cerca").isDisabled());
            assertEquals(0, salvataggi.get());
            return null;
        });
    }

    @Test void nessunCandidatoNonConsenteDiAssegnare() throws Exception {
        apri(new Simulazione() {
            @Override public Optional<PropostaSostituzione> cerca(Utente u, PostoAssegnato p) {
                return Optional.empty();
            }
        });
        cerca(0);
        suJavaFx(() -> {
            assertTrue(testo("messaggio").getText().contains("Nessun sostituto"));
            assertTrue(pulsante("assegna").isDisabled());
            return null;
        });
    }

    @Test void erroreDiScritturaRichiedeUnaNuovaRicerca() throws Exception {
        apri(new Simulazione() {
            @Override public void conferma(Utente u, PropostaSostituzione p, boolean consenso) throws SQLException {
                throw new SQLException("Guasto simulato");
            }
        });
        cerca(1);
        suJavaFx(() -> { pulsante("assegna").fire(); return null; });
        attendi();
        suJavaFx(() -> {
            assertTrue(testo("messaggio").getText().contains("non riuscita"));
            assertTrue(pulsante("assegna").isDisabled());
            assertFalse(pulsante("cerca").isDisabled());
            return null;
        });
    }
}
