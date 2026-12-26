package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class ScambiTitolareControllerTest {
    @Test void dueSchedeESenzaSessioneNessunDato() throws Exception {
        JavaFxTestSupport.suJavaFx(() -> {
            SessioneUtente.esci();
            var loader = new FXMLLoader(getClass().getResource("scambi-titolare-view.fxml"));
            TabPane schede = loader.load();
            assertEquals(2, schede.getTabs().size());
            assertEquals("Scambi da valutare (0)", schede.getTabs().getFirst().getText());
            assertEquals("Storico scambi", schede.getTabs().getLast().getText());
            schede.getSelectionModel().selectLast();
            var pagina = schede.getTabs().getLast().getContent();
            assertTrue(((Label) pagina.lookup("#messaggio")).getText().contains("titolare"));
            assertTrue(((TableView<?>) pagina.lookup("#tabella")).getItems().isEmpty());
            return null;
        });
    }
}
