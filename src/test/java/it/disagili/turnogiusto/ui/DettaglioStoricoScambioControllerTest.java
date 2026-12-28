package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.StatoScambio;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Label;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class DettaglioStoricoScambioControllerTest {
    @Test void soloLeApprovazioniMostranoTurniInvertitiEAvvisi() throws Exception {
        JavaFxTestSupport.suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("dettaglio-storico-scambio-view.fxml"));
            loader.load();
            DettaglioStoricoScambioController controller = loader.getController();
            var n = loader.getNamespace();
            var dopo = (Label) n.get("dopo");
            var avvisi = (Label) n.get("avvisi");
            controller.mostra(StoricoScambiControllerTest.voce(StatoScambio.APPROVATO));
            assertTrue(((Label) n.get("prima")).getText().contains("12/01/2027 00:30"));
            assertTrue(dopo.isVisible());
            assertTrue(dopo.getText().lines().anyMatch(r -> r.contains("Anna") && r.contains("11:30")));
            assertTrue(avvisi.getText().contains("Riposo insufficiente"));
            controller.mostra(StoricoScambiControllerTest.voce(StatoScambio.RIFIUTATO));
            assertFalse(dopo.isManaged());
            assertFalse(avvisi.isVisible());
            assertTrue(((Label) n.get("decisione")).getText().contains("Copertura insufficiente"));
            return null;
        });
    }
}
