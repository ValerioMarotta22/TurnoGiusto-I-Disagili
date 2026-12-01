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
    @Test void ilFormInviaLeGiornateIncluseEMostraLaConferma() throws Exception {
        AtomicReference<RichiestaAssenza> salvata = new AtomicReference<>();
        var service = new RichiestaAssenzaService(new RichiestaAssenzaRepository() {
            @Override public int inserisci(RichiestaAssenza r) { salvata.set(r); return 12; }
            @Override public List<RichiestaAssenza> trovaPerDipendente(int id) { return List.of(); }
        });
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/richieste-assenza-view.fxml"));
            loader.setControllerFactory(c -> new RichiesteAssenzaController(service,
                    new Utente(2, "io", TipoUtente.DIPENDENTE, 7, "Io", false)));
            Parent vista = loader.load();
            var giorno = LocalDate.of(2026, 12, 12);
            ((DatePicker) vista.lookup("#dal")).setValue(giorno);
            ((DatePicker) vista.lookup("#al")).setValue(giorno);
            ((Button) vista.lookup("#invia")).fire();
            assertEquals(giorno.plusDays(1).atStartOfDay(), salvata.get().fine());
            assertTrue(((Label) vista.lookup("#messaggio")).getText().contains("#12 inviata"));
            return null;
        });
    }
}
