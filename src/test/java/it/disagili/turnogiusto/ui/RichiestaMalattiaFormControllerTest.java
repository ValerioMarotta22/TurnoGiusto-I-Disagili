package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.RichiestaMalattiaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.sql.SQLException;
import java.time.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** FXML reale e service simulato: nessun database e nessun selettore nativo nei test. */
@ExtendWith(JavaFxTestSupport.class)
class RichiestaMalattiaFormControllerTest {
    @TempDir Path cartella;
    private static final Utente ANNA = new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);

    private static class ServiceFinto extends RichiestaMalattiaService {
        int chiamate;
        String titolo;
        CertificatoMalattia documento;
        boolean fallisce;
        final CountDownLatch entrato = new CountDownLatch(1);
        final CountDownLatch continua = new CountDownLatch(1);
        @Override public int inviaRichiesta(Utente utente, String titolo, CertificatoMalattia documento) throws SQLException {
            this.chiamate++;
            this.titolo = titolo;
            this.documento = documento;
            entrato.countDown();
            try {
                if (!continua.await(10, TimeUnit.SECONDS)) throw new SQLException("timeout del test");
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new SQLException(e); }
            if (fallisce) throw new SQLException("errore simulato");
            return 42;
        }
    }

    private FXMLLoader apri(ServiceFinto service, Utente utente) throws Exception {
        return suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("richiesta-malattia-form.fxml"));
            loader.setControllerFactory(t -> new RichiestaMalattiaFormController(service, () -> utente));
            loader.load();
            return loader;
        });
    }

    private Button pulsante(FXMLLoader loader, String id) { return (Button) loader.getNamespace().get(id); }
    private Label messaggio(FXMLLoader loader) { return (Label) loader.getNamespace().get("messaggio"); }

    private void compila(FXMLLoader loader) throws Exception {
        Path pdf = Files.writeString(cartella.resolve("certificato.pdf"), "%PDF-1.7\ncontenuto di prova");
        suJavaFx(() -> {
            ((TextField) loader.getNamespace().get("titolo")).setText("Malattia");
            ((DatePicker) loader.getNamespace().get("dataInizio")).setValue(LocalDate.of(2026, 12, 6));
            ((DatePicker) loader.getNamespace().get("dataFine")).setValue(LocalDate.of(2026, 12, 8));
            loader.<RichiestaMalattiaFormController>getController().selezionaDocumento(pdf);
            return null;
        });
    }

    @Test
    void successoSoloDopoIlSalvataggioEBloccaDoppiInvii() throws Exception {
        var service = new ServiceFinto();
        var loader = apri(service, ANNA);
        compila(loader);
        var finito = new CountDownLatch(1);
        suJavaFx(() -> {
            messaggio(loader).textProperty().addListener((o, a, b) -> { if (b.contains("inviata correttamente")) finito.countDown(); });
            pulsante(loader, "invia").fire();
            pulsante(loader, "invia").fire();
            assertTrue(pulsante(loader, "annulla").isDisabled());
            assertEquals("Invio in corso…", messaggio(loader).getText());
            return null;
        });
        try { assertTrue(service.entrato.await(10, TimeUnit.SECONDS)); }
        finally { service.continua.countDown(); }
        assertTrue(finito.await(10, TimeUnit.SECONDS));
        suJavaFx(() -> {
            assertEquals("Richiesta n. 42 inviata correttamente.", messaggio(loader).getText());
            pulsante(loader, "invia").fire();
            assertEquals(1, service.chiamate);
            assertEquals("Malattia", service.titolo);
            assertEquals("certificato.pdf", service.documento.nomeFile());
            assertEquals("Chiudi", pulsante(loader, "annulla").getText());
            return null;
        });
    }

    @Test
    void erroreConservaCampiEDocumentoERiabilitaInvio() throws Exception {
        var service = new ServiceFinto();
        service.fallisce = true;
        service.continua.countDown();
        var loader = apri(service, ANNA);
        compila(loader);
        var finito = new CountDownLatch(1);
        suJavaFx(() -> {
            messaggio(loader).textProperty().addListener((o, a, b) -> { if (b.startsWith("Invio non confermato")) finito.countDown(); });
            pulsante(loader, "invia").fire(); return null;
        });
        assertTrue(finito.await(10, TimeUnit.SECONDS));
        suJavaFx(() -> {
            assertEquals("Malattia", ((TextField) loader.getNamespace().get("titolo")).getText());
            assertEquals(LocalDate.of(2026, 12, 8), ((DatePicker) loader.getNamespace().get("dataFine")).getValue());
            assertEquals("certificato.pdf", ((Label) loader.getNamespace().get("documento")).getText());
            assertFalse(pulsante(loader, "invia").isDisabled());
            return null;
        });
    }

    @Test
    void annullaNonInviaEDatiMancantiSonoSegnalati() throws Exception {
        var service = new ServiceFinto();
        var loader = apri(service, ANNA);
        var annullamenti = new AtomicInteger();
        suJavaFx(() -> {
            loader.<RichiestaMalattiaFormController>getController().setAzioneAnnulla(annullamenti::incrementAndGet);
            pulsante(loader, "invia").fire();
            assertTrue(messaggio(loader).getText().contains("titolo"));
            pulsante(loader, "annulla").fire();
            assertEquals(1, annullamenti.get());
            assertEquals(0, service.chiamate);
            return null;
        });
    }

    @Test
    void utenteNonCollegatoNonInvia() throws Exception {
        var service = new ServiceFinto();
        var loader = apri(service, null);
        compila(loader);
        suJavaFx(() -> {
            pulsante(loader, "invia").fire();
            assertTrue(messaggio(loader).getText().contains("Accedi"));
            assertEquals(0, service.chiamate);
            return null;
        });
    }
}
