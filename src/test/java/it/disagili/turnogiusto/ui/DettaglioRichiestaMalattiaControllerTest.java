package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.RichiestaMalattiaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class DettaglioRichiestaMalattiaControllerTest {
    @Test
    void dettaglioNonModificabileEPulsanteCoerenteConLaScadenza() throws Exception {
        var oggi = LocalDate.of(2026, 12, 12);
        var utente = new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);
        for (int giorniPassati : new int[]{0, 1, 2}) {
            var fine = oggi.minusDays(giorniPassati);
            var richiesta = new RichiestaMalattia(5, "Malattia", List.of(
                    new CertificatoMalattia(fine.minusDays(2), fine, "certificato.pdf", new byte[]{1})));
            var service = new RichiestaMalattiaService(Clock.fixed(
                    oggi.atTime(12, 0).atZone(ZoneId.of("Europe/Rome")).toInstant(), ZoneId.of("Europe/Rome"))) {
                @Override public RichiestaMalattia dettaglio(Utente u, int id) {
                    assertEquals(utente, u); assertEquals(42, id); return richiesta;
                }
            };
            var pronto = new CountDownLatch(1);
            var loader = suJavaFx(() -> {
                var fxml = new FXMLLoader(getClass().getResource("dettaglio-richiesta-malattia-view.fxml"));
                fxml.setControllerFactory(t -> new DettaglioRichiestaMalattiaController(service, () -> utente, 42));
                fxml.load();
                ((Label) fxml.getNamespace().get("messaggio")).textProperty().addListener((o, a, b) -> pronto.countDown());
                return fxml;
            });
            assertTrue(pronto.await(10, TimeUnit.SECONDS));
            final boolean scaduto = giorniPassati == 2;
            suJavaFx(() -> {
                var tabella = (TableView<?>) loader.getNamespace().get("documenti");
                assertFalse(tabella.isEditable());
                assertEquals(richiesta.certificati(), tabella.getItems());
                assertEquals("Malattia", ((Label) loader.getNamespace().get("titolo")).getText());
                assertEquals(scaduto, ((Button) loader.getNamespace().get("prolunga")).isDisabled());
                assertTrue(((Button) loader.getNamespace().get("scarica")).isDisabled());
                tabella.getSelectionModel().selectFirst();
                assertFalse(((Button) loader.getNamespace().get("scarica")).isDisabled());
                // Il pulsante chiude il dettaglio, lasciando aperta la finestra proprietaria.
                var elenco = new javafx.stage.Stage();
                var dettaglio = new javafx.stage.Stage();
                try {
                    elenco.setScene(new javafx.scene.Scene(new javafx.scene.layout.VBox()));
                    elenco.show();
                    dettaglio.initOwner(elenco);
                    dettaglio.setScene(new javafx.scene.Scene(loader.getRoot()));
                    dettaglio.show();
                    ((Button) loader.getNamespace().get("indietro")).fire();
                    assertFalse(dettaglio.isShowing());
                    assertTrue(elenco.isShowing());
                } finally {
                    dettaglio.close();
                    elenco.close();
                }
                return null;
            });
        }
    }
}
