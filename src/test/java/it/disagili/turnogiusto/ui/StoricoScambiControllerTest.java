package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.StoricoScambiRepository;
import it.disagili.turnogiusto.service.*;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.LocalDate;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class StoricoScambiControllerTest {
    @AfterEach void esci() { SessioneUtente.esci(); }

    static VoceStoricoScambio voce(StatoScambio stato) {
        var giorno = LocalDate.of(2027, 1, 11);
        var cena = new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE,
                giorno.atTime(18, 0), giorno.plusDays(1).atTime(0, 30));
        var pranzo = new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE,
                giorno.plusDays(2).atTime(11, 30), giorno.plusDays(2).atTime(16, 0));
        var richiesta = new RichiestaScambio(1, 5, 8, cena, pranzo, stato,
                giorno.minusDays(2).atStartOfDay(), "Visita", 42, giorno.minusDays(1).atStartOfDay(),
                stato == StatoScambio.RIFIUTATO ? "Copertura insufficiente" : null);
        return new VoceStoricoScambio(richiesta, "Anna", "Luca", "Titolare",
                richiesta.approvata() ? "Riposo insufficiente" : null, VoceStoricoScambio.Incarichi.ALMENO_UNO);
    }

    @Test void filtriRipristinoESessioneTerminata() throws Exception {
        var lavori = new ArrayDeque<Runnable>();
        var service = new StoricoScambiService(new StoricoScambiRepository() {
            @Override public List<VoceStoricoScambio> elenco() { return List.of(voce(StatoScambio.APPROVATO)); }
        });
        var loader = new FXMLLoader(getClass().getResource("storico-scambi-view.fxml"));
        JavaFxTestSupport.suJavaFx(() -> {
            SessioneUtente.accedi(new Utente(1, "test", TipoUtente.TITOLARE, null, "Titolare", false));
            loader.setControllerFactory(t -> new StoricoScambiController(service, lavori::add));
            new Scene(loader.load(), 1150, 650);
            loader.<StoricoScambiController>getController().aggiorna();
            return null;
        });
        // Il lavoro JDBC simulato termina prima delle verifiche sulla coda JavaFX.
        lavori.remove().run();
        JavaFxTestSupport.suJavaFx(() -> {
            var n = loader.getNamespace();
            var tabella = (TableView<?>) n.get("tabella");
            var pagina = tabella.getScene().getRoot();
            pagina.applyCss();
            pagina.layout();
            assertEquals(1, tabella.getItems().size());
            assertNotNull(pagina.lookup(".con-caposala"));
            assertEquals(2, ((ComboBox<?>) n.get("persona")).getItems().size());
            var cerca = (Button) n.get("cerca");
            ((ComboBox<?>) n.get("tipo")).getSelectionModel().selectLast();
            cerca.fire();
            assertTrue(tabella.getItems().isEmpty());
            ((Button) n.get("azzera")).fire();
            assertEquals(1, tabella.getItems().size());
            ((DatePicker) n.get("dal")).setValue(LocalDate.of(2027, 1, 15));
            ((DatePicker) n.get("al")).setValue(LocalDate.of(2027, 1, 11));
            cerca.fire();
            assertTrue(tabella.getItems().isEmpty());
            ((Button) n.get("azzera")).fire();
            tabella.getSelectionModel().selectFirst();
            assertFalse(((Button) n.get("apri")).isDisabled());
            SessioneUtente.esci();
            cerca.fire();
            assertTrue(tabella.getItems().isEmpty());
            assertTrue(((ComboBox<?>) n.get("persona")).getItems().isEmpty());
            return null;
        });
    }
}
