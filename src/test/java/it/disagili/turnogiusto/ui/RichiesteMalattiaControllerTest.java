package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaMalattiaRepository.Riepilogo;
import it.disagili.turnogiusto.service.RichiestaMalattiaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** Prove con FXML reale e lettura simulata: nessun database. */
@ExtendWith(JavaFxTestSupport.class)
class RichiesteMalattiaControllerTest {
    private static final Utente ANNA = new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);
    private static class ServiceFinto extends RichiestaMalattiaService {
        List<Riepilogo> dati = List.of();
        boolean errore;
        int chiamate;
        @Override public List<Riepilogo> elencaRichieste(Utente utente) throws SQLException {
            chiamate++;
            if (errore) throw new SQLException("errore simulato");
            assertEquals(ANNA, utente);
            return dati;
        }
    }
    private FXMLLoader apri(ServiceFinto service, Utente utente, CountDownLatch pronto) throws Exception {
        return suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("richieste-malattia-view.fxml"));
            loader.setControllerFactory(t -> new RichiesteMalattiaController(service, () -> utente));
            loader.load();
            ((Label) loader.getNamespace().get("messaggio")).textProperty().addListener((o, a, b) -> pronto.countDown());
            return loader;
        });
    }

    @Test
    void mostraLoStoricoConLoStato() throws Exception {
        var service = new ServiceFinto();
        service.dati = List.of(new Riepilogo(42, "Malattia", LocalDateTime.of(2026, 12, 7, 10, 0),
                it.disagili.turnogiusto.model.StatoCertificato.INVIATO));
        var pronto = new CountDownLatch(1);
        var loader = apri(service, ANNA, pronto);
        assertTrue(pronto.await(10, TimeUnit.SECONDS));
        suJavaFx(() -> {
            var tabella = (TableView<?>) loader.getNamespace().get("tabella");
            assertEquals(service.dati, tabella.getItems());
            assertEquals("Inviato", ((TableColumn<?, ?>) loader.getNamespace().get("statoColonna")).getCellData(0));
            assertFalse(((Button) loader.getNamespace().get("nuova")).isDisabled());
            return null;
        });
    }

    @Test
    void elencoVuotoMostraMessaggioComprensibile() throws Exception {
        var pronto = new CountDownLatch(1);
        var loader = apri(new ServiceFinto(), ANNA, pronto);
        assertTrue(pronto.await(10, TimeUnit.SECONDS));
        assertEquals("Non hai ancora inviato richieste.", suJavaFx(() ->
                ((Label) loader.getNamespace().get("messaggio")).getText()));
    }

    @Test
    void erroreConsenteDiRiprovare() throws Exception {
        var service = new ServiceFinto();
        service.errore = true;
        var pronto = new CountDownLatch(1);
        var loader = apri(service, ANNA, pronto);
        assertTrue(pronto.await(10, TimeUnit.SECONDS));
        suJavaFx(() -> {
            assertTrue(((Label) loader.getNamespace().get("messaggio")).getText().startsWith("Impossibile"));
            assertFalse(((Button) loader.getNamespace().get("aggiorna")).isDisabled());
            assertTrue(((TableView<?>) loader.getNamespace().get("tabella")).getItems().isEmpty());
            return null;
        });
    }

    @Test
    void senzaSessioneNonLeggeENonPermetteNuoveRichieste() throws Exception {
        var service = new ServiceFinto();
        var loader = apri(service, null, new CountDownLatch(1));
        suJavaFx(() -> {
            assertEquals(0, service.chiamate);
            assertTrue(((Button) loader.getNamespace().get("nuova")).isDisabled());
            return null;
        });
    }
}
