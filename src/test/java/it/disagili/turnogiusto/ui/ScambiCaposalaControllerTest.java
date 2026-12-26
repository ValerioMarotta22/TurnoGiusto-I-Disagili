package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.service.ApprovazioneScambioService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.LocalDate;
import java.util.*;

import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** FXML reale e operazioni differite a mano per distinguere il clic dal salvataggio. */
@ExtendWith(JavaFxTestSupport.class)
class ScambiCaposalaControllerTest {
    private final LocalDate giorno = LocalDate.of(2027, 1, 11);
    private final Utente anna = new Utente(42, "anna", TipoUtente.DIPENDENTE, 9, "Anna", false);
    private final RichiestaScambio richiesta = new RichiestaScambio(23, 5, 8,
            new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE, giorno.atTime(18, 0), giorno.plusDays(1).atTime(0, 30)),
            new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE, giorno.plusDays(2).atTime(11, 30), giorno.plusDays(2).atTime(16, 0)),
            StatoScambio.IN_ATTESA_CAPOSALA, giorno.minusDays(1).atStartOfDay(), "Visita", null, null, null);
    private final Queue<Runnable> lavori = new ArrayDeque<>();
    private final FXMLLoader loader = new FXMLLoader(getClass().getResource("scambi-caposala-view.fxml"));
    private boolean attivo = true;
    private Boolean approvazione;
    private String rifiuto;
    private int aggiornamenti;

    private Button pulsante(String id) { return (Button) loader.getNamespace().get(id); }
    private Label testo(String id) { return (Label) loader.getNamespace().get(id); }
    private TableView<?> tabella() { return (TableView<?>) loader.getNamespace().get("richieste"); }

    private void completa() throws Exception {
        lavori.remove().run();
        suJavaFx(() -> null);
    }

    private void avvia(List<String> avvisi) throws Exception {
        suJavaFx(() -> {
            var service = new ApprovazioneScambioService() {
                @Override public List<Voce> inAttesaCaposala(Utente u, String codice) {
                    assertEquals(anna, u);
                    assertEquals("ABC", codice);
                    return approvazione == null && rifiuto == null
                            ? List.of(new Voce(richiesta, "Luca", "Eva")) : List.of();
                }
                @Override public void rifiutaCaposala(Utente u, String codice, RichiestaScambio vista, String motivo) {
                    assertEquals(anna, u);
                    assertEquals("ABC", codice);
                    assertEquals(richiesta, vista);
                    rifiuto = motivo;
                }
            };
            var controller = new ScambiCaposalaController(service) {
                @Override Valutazione prepara(int id) {
                    assertEquals(23, id);
                    return new Valutazione(richiesta, avvisi, ok -> approvazione = ok);
                }
            };
            loader.setControllerFactory(t -> controller);
            loader.load();
            controller.avvia(() -> anna, new AccessoServizioCaposala("ABC", 9, giorno, Servizio.CENA),
                    lavori::add, () -> attivo, () -> aggiornamenti++);
            return null;
        });
    }

    private void apri(List<String> avvisi) throws Exception {
        avvia(avvisi);
        completa();
        suJavaFx(() -> {
            assertTrue(pulsante("valuta").isDisabled());
            tabella().getSelectionModel().selectFirst();
            pulsante("valuta").fire();
            return null;
        });
        completa();
    }

    @Test void avvisiRichiedonoConfermaESoloDopoIlSalvataggioSiAggiornanoIColleghi() throws Exception {
        apri(List.of("Riposo insufficiente"));
        suJavaFx(() -> {
            assertTrue(testo("cambi").getText().contains("Luca → Eva"));
            assertTrue(testo("cambi").getText().contains("Eva → Luca"));
            assertTrue(testo("vincoli").getText().contains("Riposo insufficiente"));
            pulsante("approva").fire();
            assertTrue(lavori.isEmpty());
            ((CheckBox) loader.getNamespace().get("conferma")).fire();
            pulsante("approva").fire();
            pulsante("approva").fire();
            assertEquals(1, lavori.size());
            assertEquals(0, aggiornamenti);
            return null;
        });
        completa();
        completa();
        suJavaFx(() -> {
            assertEquals(Boolean.TRUE, approvazione);
            assertEquals(1, aggiornamenti);
            assertTrue(tabella().getItems().isEmpty());
            assertTrue(testo("stato").getText().contains("approvato"));
            return null;
        });
    }

    @Test void rifiutoRichiedeMotivoENonRicaricaLaSquadra() throws Exception {
        apri(List.of());
        suJavaFx(() -> {
            assertFalse(((CheckBox) loader.getNamespace().get("conferma")).isVisible());
            pulsante("rifiuta").fire();
            assertTrue(lavori.isEmpty());
            ((TextArea) loader.getNamespace().get("ragione")).setText("  Copertura insufficiente  ");
            pulsante("rifiuta").fire();
            return null;
        });
        completa();
        completa();
        assertEquals("Copertura insufficiente", rifiuto);
        assertNull(approvazione);
        assertEquals(0, aggiornamenti);
    }

    @Test void uscitaDuranteLaLetturaScartaLaRisposta() throws Exception {
        avvia(List.of());
        suJavaFx(() -> { attivo = false; return null; });
        completa();
        suJavaFx(() -> {
            assertTrue(tabella().getItems().isEmpty());
            assertTrue(testo("stato").getText().contains("Accedi"));
            return null;
        });
    }
}
