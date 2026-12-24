package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class GestioneScambiControllerTest {
    @Test void senzaSessioneNonLeggeLaCoda() throws Exception {
        JavaFxTestSupport.suJavaFx(() -> {
            SessioneUtente.esci();
            var loader = new FXMLLoader(getClass().getResource("gestione-scambi-view.fxml"));
            loader.load();
            assertTrue(((Button) loader.getNamespace().get("apri")).isDisabled());
            assertTrue(((Label) loader.getNamespace().get("messaggio")).getText().contains("titolare"));
            return null;
        });
    }
}
