package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.TipoUtente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.MenuBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** Le pagine aperte dal menu leggono il database. Il test non invia modifiche. */
@Tag("database")
@ExtendWith(JavaFxTestSupport.class)
class ScorrimentoSchermateTest {
    private static final Utente TITOLARE = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private static final Utente DIPENDENTE = new Utente(2, "sara.neri", TipoUtente.DIPENDENTE, 4, "Sara Neri", true);

    @AfterEach void esci() {
        SessioneUtente.esci();
    }

    @Test void generaPiano() throws Exception {
        verifica(TITOLARE, "Genera piano settimanale", "genera", "salvaBozza", "visualizzaCaposala");
    }

    @Test void modificaPiano() throws Exception {
        verifica(TITOLARE, "Modifica piano settimanale", "carica", "sostituisci", "copriPosto", "salva", "annulla");
    }

    @Test void disponibilitaPartTime() throws Exception {
        verifica(TITOLARE, "Disponibilità part-time", "aggiornaDipendentiButton", "rimuoviButton", "ricaricaButton", "salvaButton");
    }

    @Test void richiesteDelPersonale() throws Exception {
        verifica(TITOLARE, "Valuta richieste", "aggiorna", "verificaCopertura", "approva", "rifiuta");
    }

    @Test void certificati() throws Exception {
        verifica(TITOLARE, "Valida certificati", "aggiorna", "scarica", "valida", "rifiuta");
    }

    @Test void mieiTurni() throws Exception {
        verifica(DIPENDENTE, "Il mio piano settimanale", "mostra");
    }

    @Test void ferieEPermessi() throws Exception {
        verifica(DIPENDENTE, "Ferie e permessi", "invia", "annullaModifica", "aggiorna", "modifica", "elimina");
    }

    @Test void scambiDiTurno() throws Exception {
        verifica(DIPENDENTE, "Scambi di turno", "invia", "accetta", "rifiuta", "aggiorna");
    }

    @Test void oreLavorate() throws Exception {
        verifica(TITOLARE, "Ore lavorate", "calcola");
    }

    @Test void riepilogoMensile() throws Exception {
        verifica(TITOLARE, "Riepilogo mensile e consulente", "aggiorna", "esporta");
    }

    private void verifica(Utente utente, String voce, String... pulsanti) throws Exception {
        SessioneUtente.accedi(utente);
        suJavaFx(() -> {
            BorderPane finestra = FXMLLoader.load(getClass().getResource("/it/disagili/turnogiusto/main-view.fxml"));
            new Scene(finestra, 1000, 700);
            MenuBar menu = (MenuBar) finestra.getTop();
            menu.getMenus().stream().flatMap(m -> m.getItems().stream())
                    .filter(v -> voce.equals(v.getText())).findFirst().orElseThrow().fire();
            var schermata = ((StackPane) finestra.getCenter()).getChildren().getFirst();
            if (schermata instanceof TabPane schede) {
                schermata = schede.getSelectionModel().getSelectedItem().getContent();
            }
            ScrollPane pagina = assertInstanceOf(ScrollPane.class, schermata, voce);
            for (int[] misura : List.of(new int[]{1000, 700}, new int[]{800, 540},
                    new int[]{640, 420}, new int[]{1000, 700})) {
                finestra.resize(misura[0], misura[1]);
                finestra.applyCss();
                finestra.layout();
                for (String id : pulsanti) verificaPulsante(pagina, id);
                assertEquals(0, menu.localToScene(0, 0).getY(), 1);
            }
            return null;
        });
    }

    private void verificaPulsante(ScrollPane pagina, String id) {
        Button tasto = assertInstanceOf(Button.class, pagina.lookup("#" + id), id);
        assertTrue(tasto.isVisible() && tasto.isManaged(), id);
        assertNotNull(tasto.getOnAction(), id);
        assertTrue(tasto.getWidth() + 1 >= tasto.prefWidth(-1), id);

        // Porta il pulsante al centro dell'area visibile, nei limiti dello scorrimento.
        var contenuto = pagina.getContent();
        var posizione = contenuto.sceneToLocal(tasto.localToScene(tasto.getLayoutBounds()));
        double altezza = pagina.getViewportBounds().getHeight();
        double corsa = contenuto.getLayoutBounds().getHeight() - altezza;
        pagina.setVvalue(corsa <= 0 ? 0 : Math.clamp((posizione.getCenterY() - altezza / 2) / corsa, 0, 1));
        pagina.layout();
        var area = pagina.sceneToLocal(tasto.localToScene(tasto.getLayoutBounds()));
        String descrizione = id + " " + area + " nella pagina " + pagina.getViewportBounds();
        assertTrue(area.getMinX() >= 0 && area.getMaxX() <= pagina.getWidth(), descrizione);
        assertTrue(area.getMinY() >= 0 && area.getMaxY() <= pagina.getHeight(), descrizione);
    }
}
