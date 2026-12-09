package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** Carica il menu reale senza aprire pagine che richiedono il database. */
@ExtendWith(JavaFxTestSupport.class)
class MenuCertificatiTest {
    @Test
    void menuCertificatiVisibileSoltantoAiDipendenti() throws Exception {
        var utenti = new Utente[]{
                new Utente(1, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false),
                new Utente(2, "luca", TipoUtente.DIPENDENTE, 6, "Luca", true),
                new Utente(3, "titolare", TipoUtente.TITOLARE, null, "Titolare", false), null};
        try {
            for (var utente : utenti) {
                suJavaFx(() -> {
                    if (utente == null) SessioneUtente.esci(); else SessioneUtente.accedi(utente);
                    var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/main-view.fxml"));
                    // Questa prova riguarda US17: non esegue la lettura US23 in background.
                    loader.setControllerFactory(tipo -> new it.disagili.turnogiusto.controller.MainController(
                            new it.disagili.turnogiusto.service.GestioneCaposalaService(), lavoro -> {}));
                    loader.load();
                    var menu = (Menu) loader.getNamespace().get("menuRichiesteCertificati");
                    var barra = (MenuBar) loader.getNamespace().get("barra");
                    assertEquals(utente != null && !utente.isTitolare(), barra.getMenus().contains(menu));
                    assertNotNull(menu.getItems().getFirst().getOnAction());
                    return null;
                });
            }
        } finally { SessioneUtente.esci(); }
    }
}
