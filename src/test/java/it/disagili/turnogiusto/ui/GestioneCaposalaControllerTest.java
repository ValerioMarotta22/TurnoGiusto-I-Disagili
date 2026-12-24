package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.GestioneCaposalaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** FXML reale, sessione e service simulati. Non apre connessioni al database. */
@ExtendWith(JavaFxTestSupport.class)
class GestioneCaposalaControllerTest {
    private static final Utente ANNA = new Utente(100, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);

    private static class Vista {
        Utente utente = ANNA;
        Exception errore;
        int chiamate;
        final List<Runnable> lavori = new ArrayList<>();
        FXMLLoader loader;
        TextField codice;
        Button accedi;
        Button esci;
        Label messaggio;
        VBox dettaglio;
        TableView<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio> colleghi;
        boolean erroreColleghi;

        void apri() throws Exception {
            suJavaFx(() -> {
                var service = new GestioneCaposalaService() {
                    @Override public List<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio>
                            colleghi(Utente u, String codice) throws SQLException {
                        assertEquals(ANNA, u); assertEquals("ABC123", codice);
                        if (erroreColleghi) throw new SQLException("Errore lettura colleghi");
                        return List.of(new it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio(
                                6, "Luca Rossi", Ruolo.CUOCO, LocalDate.of(2026,12,13).atTime(17,0),
                                LocalDate.of(2026,12,14).atStartOfDay()));
                    }
                    @Override public List<it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.Riepilogo>
                            certificati(Utente u, String codice) { return List.of(); }
                    @Override public AccessoServizioCaposala accedi(Utente corrente, String testo) throws SQLException {
                        assertEquals(ANNA, corrente);
                        assertEquals("ABC123", testo);
                        chiamate++;
                        if (errore instanceof SQLException sql) throw sql;
                        if (errore instanceof RuntimeException runtime) throw runtime;
                        return new AccessoServizioCaposala("ABC123", 5, LocalDate.of(2026, 12, 13), Servizio.CENA);
                    }
                };
                loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/gestione-caposala-view.fxml"));
                loader.setControllerFactory(tipo -> new GestioneCaposalaController(service, () -> utente, lavori::add));
                loader.load();
                codice = (TextField) loader.getNamespace().get("codice");
                accedi = (Button) loader.getNamespace().get("accedi");
                esci = (Button) loader.getNamespace().get("esciServizio");
                messaggio = (Label) loader.getNamespace().get("messaggio");
                dettaglio = (VBox) loader.getNamespace().get("dettaglio");
                colleghi = (TableView<it.disagili.turnogiusto.repository.GestioneCaposalaRepository.CollegaServizio>)
                        loader.getNamespace().get("colleghi");
                return null;
            });
        }

        void invia() throws Exception {
            suJavaFx(() -> { codice.setText("ABC123"); accedi.fire(); return null; });
        }

        void completa() throws Exception {
            // Esegue il Task fuori dal thread grafico, poi attende la gestione dell'esito.
            lavori.removeFirst().run();
            suJavaFx(() -> null);
        }
    }

    @Test void accessoMostraIlServizioSoloDopoLaRispostaEConsenteDiUscire() throws Exception {
        var v = new Vista(); v.apri(); v.invia();
        suJavaFx(() -> {
            assertFalse(v.dettaglio.isVisible());
            assertTrue(v.colleghi.getItems().isEmpty());
            assertTrue(v.accedi.isDisabled());
            v.accedi.fire();
            assertEquals(1, v.lavori.size());
            return null;
        });
        v.completa();
        suJavaFx(() -> {
            assertTrue(v.dettaglio.isVisible());
            assertEquals("Cena del 13/12/2026", ((Label) v.loader.getNamespace().get("servizio")).getText());
            assertEquals(1, v.chiamate);
            assertEquals(1, v.colleghi.getItems().size());
            assertEquals("Luca Rossi", v.colleghi.getItems().getFirst().nome());
            var orario = (TableColumn<?, ?>) v.loader.getNamespace().get("collegaOrario");
            assertEquals("17:00 - 00:00 del 14/12", orario.getCellData(0));
            v.esci.fire();
            assertFalse(v.dettaglio.isVisible());
            assertTrue(v.colleghi.getItems().isEmpty());
            assertEquals("", v.codice.getText());
            return null;
        });
    }

    @Test void scambiCaricatiSoloSuSelezioneERimossiAllUscita() throws Exception {
        var v = new Vista(); v.apri(); v.invia(); v.completa();
        suJavaFx(() -> {
            var tab = (Tab) v.loader.getNamespace().get("scambi");
            assertNull(tab.getContent());
            assertTrue(v.lavori.isEmpty());
            tab.getTabPane().getSelectionModel().select(tab);
            assertNotNull(tab.getContent().lookup("#richieste"));
            assertEquals(1, v.lavori.size()); // Non eseguiamo la lettura JDBC reale.
            v.esci.fire();
            assertNull(tab.getContent());
            assertFalse(tab.isSelected());
            return null;
        });
    }

    @Test void codiceVuotoNonAvviaLetture() throws Exception {
        var v = new Vista(); v.apri();
        suJavaFx(() -> {
            v.accedi.fire();
            assertTrue(v.lavori.isEmpty());
            assertEquals("Inserisci il codice del servizio.", v.messaggio.getText());
            return null;
        });
    }

    @Test void erroreConservaIlCodiceENascondeUnPrecedenteAccesso() throws Exception {
        var v = new Vista(); v.apri(); v.invia(); v.completa();
        v.errore = new IllegalArgumentException("Incarico non disponibile.");
        v.invia(); v.completa();
        suJavaFx(() -> {
            assertEquals("ABC123", v.codice.getText());
            assertFalse(v.dettaglio.isVisible());
            assertFalse(v.accedi.isDisabled());
            assertEquals("Incarico non disponibile.", v.messaggio.getText());
            return null;
        });
    }

    @Test void erroreTecnicoNonEsponeDettagliSql() throws Exception {
        var v = new Vista(); v.errore = new SQLException("dettagli SQL riservati");
        v.apri(); v.invia(); v.completa();
        suJavaFx(() -> {
            assertFalse(v.dettaglio.isVisible());
            assertFalse(v.messaggio.getText().contains("SQL"));
            assertTrue(v.messaggio.getText().contains("riprova"));
            assertEquals("ABC123", v.codice.getText());
            return null;
        });
    }

    @Test void cambioSessioneDuranteLaLetturaNonMostraIlServizio() throws Exception {
        var v = new Vista(); v.apri(); v.invia();
        suJavaFx(() -> { v.utente = null; return null; });
        v.completa();
        suJavaFx(() -> {
            assertFalse(v.dettaglio.isVisible());
            assertTrue(v.accedi.isDisabled());
            assertEquals("", v.codice.getText());
            assertTrue(v.messaggio.getText().contains("sessione è cambiata"));
            assertTrue(v.colleghi.getItems().isEmpty());
            return null;
        });
    }

    @Test void erroreColleghiNonLasciaVisibiliDatiDelPrecedenteAccesso() throws Exception {
        var v = new Vista(); v.apri(); v.invia(); v.completa();
        v.erroreColleghi = true;
        v.invia(); v.completa();
        suJavaFx(() -> {
            assertFalse(v.dettaglio.isVisible());
            assertTrue(v.colleghi.getItems().isEmpty());
            assertTrue(v.messaggio.getText().contains("Impossibile caricare il servizio"));
            return null;
        });
    }

    @Test void titolareESessioneAssenteNonPossonoAvviareLAccesso() throws Exception {
        for (Utente utente : new Utente[]{null, new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false)}) {
            var v = new Vista(); v.utente = utente; v.apri();
            suJavaFx(() -> {
                assertTrue(v.accedi.isDisabled());
                assertTrue(v.codice.isDisabled());
                assertFalse(v.dettaglio.isVisible());
                assertTrue(v.lavori.isEmpty());
                return null;
            });
        }
    }
}
