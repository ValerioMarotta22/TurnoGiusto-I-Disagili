package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.repository.DipendenteRepository;
import it.disagili.turnogiusto.repository.PianoRepository;
import it.disagili.turnogiusto.service.ConfrontoEquitaService;
import it.disagili.turnogiusto.service.ConfrontoEquitaService.Confronto;
import it.disagili.turnogiusto.service.ConfrontoEquitaService.Conteggio;
import it.disagili.turnogiusto.service.ConfrontoEquitaService.Riga;
import it.disagili.turnogiusto.support.AssenzeInMemoria;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;

import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** US-20: la schermata di confronto, con un service finto: non serve il database. */
@ExtendWith(JavaFxTestSupport.class)
class ConfrontoEquitaControllerTest {

    private static final LocalDate LUNEDI = LocalDate.of(2026, 11, 30);

    private static class ServiceFinto extends ConfrontoEquitaService {
        List<Riga> righe = List.of();
        List<LocalDate> senzaPiano = List.of();
        boolean databaseSpento;
        LocalDate ultimoLunedi;
        int ultimeSettimane;

        ServiceFinto() {
            super(new PianoRepository(), new DipendenteRepository(), AssenzeInMemoria.service());
        }

        @Override
        public Confronto confronta(LocalDate lunedi, int settimane) throws SQLException {
            ultimoLunedi = lunedi;
            ultimeSettimane = settimane;
            if (databaseSpento) throw new SQLException("spento");
            return new Confronto(lunedi.minusWeeks(settimane - 1L), lunedi.plusDays(6), settimane, senzaPiano, righe);
        }
    }

    private static Riga anna() {
        return new Riga(1, "Anna Rossi", Ruolo.CAMERIERE, false, false,
                new Conteggio(6, 8.0 / 3, true), new Conteggio(1, 0.5, false), 7);
    }

    private static Riga sara() {
        return new Riga(2, "Sara Neri", Ruolo.CAMERIERE, true, false,
                new Conteggio(1, 8.0 / 3, false), new Conteggio(0, 0.5, false), 1);
    }

    private Parent apri(ServiceFinto service) throws Exception {
        ConfrontoEquitaController controller = new ConfrontoEquitaController(service);
        return suJavaFx(() -> {
            FXMLLoader caricatore = new FXMLLoader(
                    getClass().getResource("/it/disagili/turnogiusto/ui/confronto-equita-view.fxml"));
            caricatore.setControllerFactory(tipo -> controller);
            Parent radice = caricatore.load();
            // con una scena e un layout la tabella crea le celle vere, con testo e stile
            new Scene(radice, 900, 600);
            radice.applyCss();
            radice.layout();
            return radice;
        });
    }

    private static String testo(Parent radice, String id) throws Exception {
        return suJavaFx(() -> ((Label) radice.lookup("#" + id)).getText());
    }

    private static List<String> celle(Parent radice, boolean soloEvidenziate) throws Exception {
        return suJavaFx(() -> radice.lookup("#tabella").lookupAll(soloEvidenziate ? ".squilibrio" : ".table-cell")
                .stream().map(n -> ((TableCell<?, ?>) n).getText()).filter(t -> t != null).toList());
    }

    @Test
    void allAperturaConfrontaLeUltimeQuattroSettimane() throws Exception {
        ServiceFinto service = new ServiceFinto();
        service.righe = List.of(anna(), sara());

        Parent radice = apri(service);

        assertEquals(4, service.ultimeSettimane);
        assertEquals(DayOfWeek.MONDAY, service.ultimoLunedi.getDayOfWeek());
        int righe = suJavaFx(() -> ((TableView<?>) radice.lookup("#tabella")).getItems().size());
        assertEquals(2, righe);
        assertTrue(celle(radice, false).containsAll(List.of("Anna Rossi", "Sara Neri", "7")));
    }

    @Test
    void loSquilibrioEEvidenziatoSoloDoveCe() throws Exception {
        ServiceFinto service = new ServiceFinto();
        service.righe = List.of(anna(), sara());

        Parent radice = apri(service);

        assertEquals(List.of("Troppi serali", "6 turni. Media del ruolo: 3 turni"), celle(radice, true));
        assertTrue(celle(radice, false).contains("Cameriere (part-time)"));
        assertTrue(testo(radice, "messaggio").contains("1 dipendente in squilibrio."));
    }

    @Test
    void indicaChiHaAvutoAssenze() throws Exception {
        ServiceFinto service = new ServiceFinto();
        service.righe = List.of(new Riga(3, "Marco Blu", Ruolo.CAMERIERE, false, true,
                new Conteggio(1, 1.0, false), new Conteggio(0, 0.5, false), 1));

        Parent radice = apri(service);

        assertTrue(celle(radice, false).contains("Cameriere (con assenze)"));
    }

    @Test
    void diceQualiSettimaneHaSaltato() throws Exception {
        ServiceFinto service = new ServiceFinto();
        service.righe = List.of(sara());
        service.senzaPiano = List.of(LUNEDI);

        Parent radice = apri(service);

        assertTrue(testo(radice, "messaggio").contains("Settimane con un piano: 3 su 4."));
        assertTrue(testo(radice, "messaggio").contains("quella del 30/11/2026"));
        assertTrue(testo(radice, "messaggio").contains("Nessuno squilibrio."));
    }

    @Test
    void senzaPianiLoDice() throws Exception {
        ServiceFinto service = new ServiceFinto();
        service.senzaPiano = List.of(LUNEDI, LUNEDI.plusWeeks(1), LUNEDI.plusWeeks(2), LUNEDI.plusWeeks(3));

        Parent radice = apri(service);

        assertEquals("Nel periodo scelto non c'è nessun piano salvato.", testo(radice, "messaggio"));
    }

    @Test
    void conIlDatabaseSpentoMostraUnErrore() throws Exception {
        ServiceFinto service = new ServiceFinto();
        service.databaseSpento = true;

        Parent radice = apri(service);

        assertTrue(testo(radice, "messaggio").contains("database"));
        assertTrue(suJavaFx(() -> radice.lookup("#messaggio").getStyleClass().contains("errore")));
    }
}
