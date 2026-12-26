package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.StatoCertificato;
import it.disagili.turnogiusto.model.TipoUtente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.ValidazioneCertificatiRepository.Voce;
import it.disagili.turnogiusto.service.ValidazioneCertificatiService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** US15: la schermata del titolare, con un service finto: non serve il database. */
@ExtendWith(JavaFxTestSupport.class)
class ValidazioneCertificatiControllerTest {

    private static final Utente TITOLARE = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private static final LocalDate GIORNO = LocalDate.of(2027, 1, 11);

    private static class ServiceFinto extends ValidazioneCertificatiService {
        ServiceFinto() { this(GIORNO); }
        ServiceFinto(LocalDate oggi) {
            super(java.time.Clock.fixed(oggi.atStartOfDay(java.time.ZoneOffset.UTC).toInstant(), java.time.ZoneOffset.UTC));
        }
        final List<String> chiamate = new ArrayList<>();
        List<Voce> voci = List.of(
                voce(1, StatoCertificato.INVIATO, "Anna Neri", "Leggibile"),
                voce(2, StatoCertificato.VALIDATO, null, null),
                voce(3, StatoCertificato.INVIATO, null, null));

        @Override public List<Voce> elenco(Utente utente) throws SQLException {
            return voci;
        }

        @Override public void valida(Utente utente, int id) {
            chiamate.add("valida " + id);
        }
    }

    private static Voce voce(int id, StatoCertificato stato, String controllatoDa, String nota) {
        return new Voce(id, 5, "Mario Rossi", "Influenza", GIORNO, GIORNO.plusDays(1), "certificato.pdf",
                stato, controllatoDa, nota, null);
    }

    private FXMLLoader apri(ValidazioneCertificatiService servizio, Utente utente) throws Exception {
        return suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("validazione-certificati-view.fxml"));
            loader.setControllerFactory(t -> new ValidazioneCertificatiController(servizio, utente));
            loader.load();
            return loader;
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> T elemento(FXMLLoader loader, String id) {
        return (T) loader.getNamespace().get(id);
    }

    private static String cella(FXMLLoader loader, String colonna, int riga) {
        TableColumn<?, ?> c = elemento(loader, colonna);
        return (String) c.getCellData(riga);
    }

    @Test
    void scadutoRestaConsultabileEMantieneLeDecisioniPrecedenti() throws Exception {
        var servizio = new ServiceFinto(GIORNO.plusDays(2));
        var loader = apri(servizio, TITOLARE);
        suJavaFx(() -> {
            TableView<Voce> tabella = elemento(loader, "tabella");
            tabella.getSelectionModel().selectFirst();
            assertEquals("Scaduto", cella(loader, "statoColonna", 0));
            assertEquals("Validato", cella(loader, "statoColonna", 1));
            Button valida = elemento(loader, "valida");
            assertTrue(valida.isDisabled());
            assertTrue(((Button) elemento(loader, "rifiuta")).isDisabled());
            assertFalse(((Button) elemento(loader, "scarica")).isDisabled());
            valida.fire();
            assertTrue(servizio.chiamate.isEmpty());
            return null;
        });
    }

    @Test
    void mostraControlloENotaDelCaposala() throws Exception {
        var loader = apri(new ServiceFinto(), TITOLARE);

        suJavaFx(() -> {
            assertEquals("Controllato da Anna Neri", cella(loader, "controlloColonna", 0));
            assertEquals("Leggibile", cella(loader, "notaColonna", 0));
            assertEquals("Da validare", cella(loader, "statoColonna", 0));
            assertEquals("Nessun controllo del caposala", cella(loader, "controlloColonna", 1));
            // Appena inviato, senza controllo: per il titolare e' gia' da validare.
            assertEquals("Da validare", cella(loader, "statoColonna", 2));
            assertEquals("Nessun controllo del caposala", cella(loader, "controlloColonna", 2));
            assertEquals("Validato", cella(loader, "statoColonna", 1));
            return null;
        });
    }

    @Test
    void ilRiquadroMostraICommentiDelCertificatoSelezionato() throws Exception {
        var loader = apri(new ServiceFinto(), TITOLARE);

        suJavaFx(() -> {
            TableView<Voce> tabella = elemento(loader, "tabella");
            TextArea commenti = elemento(loader, "commenti");
            assertEquals("", commenti.getText());
            tabella.getSelectionModel().select(0);
            assertEquals("Leggibile", commenti.getText());
            tabella.getSelectionModel().select(1);
            assertEquals("", commenti.getText());
            return null;
        });
    }

    @Test
    void siValidaSoloCioCheEDaValidare() throws Exception {
        var servizio = new ServiceFinto();
        var loader = apri(servizio, TITOLARE);

        suJavaFx(() -> {
            TableView<Voce> tabella = elemento(loader, "tabella");
            Button valida = elemento(loader, "valida");
            assertTrue(valida.isDisabled()); // niente di selezionato
            tabella.getSelectionModel().select(1);
            assertTrue(valida.isDisabled()); // gia' validato
            tabella.getSelectionModel().select(0);
            assertFalse(valida.isDisabled());
            valida.fire();
            // Un certificato appena inviato, non ancora controllato dal caposala, si decide subito.
            tabella.getSelectionModel().select(2);
            assertFalse(valida.isDisabled());
            valida.fire();
            return null;
        });

        assertEquals(List.of("valida 1", "valida 3"), servizio.chiamate);
    }

    @Test
    void ilRifiutoSenzaMotivoMostraPercheNonVaAvanti() throws Exception {
        var loader = apri(new ServiceFinto(), TITOLARE);

        suJavaFx(() -> {
            TableView<Voce> tabella = elemento(loader, "tabella");
            tabella.getSelectionModel().select(0);
            ((TextArea) elemento(loader, "motivo")).setText(" ");
            ((Button) elemento(loader, "rifiuta")).fire();
            assertTrue(((Label) elemento(loader, "messaggio")).getText().startsWith("Scrivi il motivo"));
            return null;
        });
    }

    @Test
    void unDipendenteNonVedeNiente() throws Exception {
        var dipendente = new Utente(2, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);
        var loader = apri(new ServiceFinto(), dipendente);

        suJavaFx(() -> {
            assertTrue(((TableView<?>) elemento(loader, "tabella")).getItems().isEmpty());
            assertTrue(((Button) elemento(loader, "aggiorna")).isDisabled());
            return null;
        });
    }
}
