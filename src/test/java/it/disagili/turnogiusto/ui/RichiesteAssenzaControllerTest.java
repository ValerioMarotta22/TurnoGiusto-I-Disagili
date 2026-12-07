package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaAssenzaRepository;
import it.disagili.turnogiusto.service.RichiestaAssenzaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;

@ExtendWith(JavaFxTestSupport.class)
class RichiesteAssenzaControllerTest {
    @Test void unaDataPassataMostraErroreSenzaSalvareFerieOPermessi() throws Exception {
        var service = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
            @Override public int inserisci(RichiestaAssenza r) {
                fail("Una data passata non deve arrivare alla scrittura");
                return 0;
            }
            @Override public List<RichiestaAssenza> trovaPerDipendente(int id) { return List.of(); }
        }, it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/richieste-assenza-view.fxml"));
            loader.setControllerFactory(c -> new RichiesteAssenzaController(service,
                    new Utente(2, "io", TipoUtente.DIPENDENTE, 7, "Io", false)));
            Parent vista = loader.load();
            for (TipoAssenza tipo : List.of(TipoAssenza.FERIE, TipoAssenza.PERMESSO)) {
                @SuppressWarnings("unchecked")
                ComboBox<TipoAssenza> scelta = (ComboBox<TipoAssenza>) vista.lookup("#tipo");
                scelta.setValue(tipo);
                ((DatePicker) vista.lookup("#dal")).setValue(LocalDate.of(2026, 12, 3));
                ((DatePicker) vista.lookup("#al")).setValue(LocalDate.of(2026, 12, 3));
                ((Button) vista.lookup("#invia")).fire();
                assertTrue(((Label) vista.lookup("#messaggio")).getText().contains("data passata"));
                assertTrue(((TableView<?>) vista.lookup("#tabella")).getItems().isEmpty());
            }
            return null;
        });
    }

    @Test void ilFormInviaLeGiornateIncluseEMostraLaConferma() throws Exception {
        AtomicReference<RichiestaAssenza> salvata = new AtomicReference<>();
        var service = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
            @Override public int inserisci(RichiestaAssenza r) { salvata.set(r); return 12; }
            @Override public List<RichiestaAssenza> trovaPerDipendente(int id) { return List.of(); }
        }, it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/richieste-assenza-view.fxml"));
            loader.setControllerFactory(c -> new RichiesteAssenzaController(service,
                    new Utente(2, "io", TipoUtente.DIPENDENTE, 7, "Io", false)));
            Parent vista = loader.load();
            var giorno = LocalDate.of(2026, 12, 12);
            assertEquals(LocalDate.now(), ((DatePicker) vista.lookup("#dal")).getValue());
            assertEquals(LocalDate.now().plusDays(1), ((DatePicker) vista.lookup("#al")).getValue());
            ((DatePicker) vista.lookup("#dal")).setValue(giorno);
            assertEquals(giorno.plusDays(1), ((DatePicker) vista.lookup("#al")).getValue());
            // Il suggerimento non impedisce di chiedere una sola giornata.
            ((DatePicker) vista.lookup("#al")).setValue(giorno);
            ((Button) vista.lookup("#invia")).fire();
            assertEquals(giorno.plusDays(1).atStartOfDay(), salvata.get().fine());
            assertTrue(((Label) vista.lookup("#messaggio")).getText().contains("#12 inviata"));
            assertEquals(LocalDate.now(), ((DatePicker) vista.lookup("#dal")).getValue());
            assertEquals(LocalDate.now().plusDays(1), ((DatePicker) vista.lookup("#al")).getValue());
            return null;
        });
    }

    @Test void passandoAiPermessiProponeLaStessaGiornataSenzaEstendereLaRichiesta() throws Exception {
        AtomicReference<RichiestaAssenza> salvata = new AtomicReference<>();
        var service = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
            @Override public int inserisci(RichiestaAssenza r) { salvata.set(r); return 12; }
            @Override public List<RichiestaAssenza> trovaPerDipendente(int id) { return List.of(); }
        }, it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/richieste-assenza-view.fxml"));
            loader.setControllerFactory(c -> new RichiesteAssenzaController(service,
                    new Utente(2, "io", TipoUtente.DIPENDENTE, 7, "Io", false)));
            Parent vista = loader.load();
            var giorno = LocalDate.of(2027, 2, 1);
            var dal = (DatePicker) vista.lookup("#dal");
            var al = (DatePicker) vista.lookup("#al");
            @SuppressWarnings("unchecked")
            var tipo = (ComboBox<TipoAssenza>) vista.lookup("#tipo");
            dal.setValue(giorno);
            tipo.setValue(TipoAssenza.PERMESSO);
            assertEquals(giorno, al.getValue());
            tipo.setValue(TipoAssenza.FERIE);
            assertEquals(giorno.plusDays(1), al.getValue());
            tipo.setValue(TipoAssenza.PERMESSO);
            dal.setValue(giorno.plusDays(2));
            ((Button) vista.lookup("#invia")).fire();
            assertEquals(giorno.plusDays(2).atTime(9, 0), salvata.get().inizio());
            assertEquals(giorno.plusDays(2).atTime(10, 0), salvata.get().fine());
            return null;
        });
    }
}
