package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Voce;
import it.disagili.turnogiusto.service.ApprovazioneScambioService;
import it.disagili.turnogiusto.service.ApprovazioneScambioService.*;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(JavaFxTestSupport.class)
class DettaglioScambioControllerTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 12, 21);
    private static final RiferimentoTurno A = new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE,
            LUNEDI.atTime(11,30), LUNEDI.atTime(16,0));
    private static final RiferimentoTurno B = new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE,
            LUNEDI.plusDays(2).atTime(18,0), LUNEDI.plusDays(3).atTime(0,30));

    private FXMLLoader apri(List<Sostituzione> scelte, List<String> avvisi) throws Exception {
        var loader = new FXMLLoader(getClass().getResource("dettaglio-scambio-view.fxml"));
        loader.load();
        var r = new RichiestaScambio(1, 5, 8, A, B, StatoScambio.IN_ATTESA_TITOLARE,
                LUNEDI.atTime(9,0), "Impegno", null, null, null);
        var vista = new Anteprima(r, new PianoSettimanale(LUNEDI, List.of()), scelte, avvisi);
        DettaglioScambioController controller = loader.getController();
        controller.mostra(new ApprovazioneScambioService(),
                new Utente(42, "titolare", TipoUtente.TITOLARE, null, "Titolare", false),
                new Voce(r, "Anna", "Luca"), vista, esito -> fail("Nessuna scrittura attesa"));
        return loader;
    }

    @Test void unServizioAutomaticoEUnoManualeRichiedonoAncoraLaConfermaDegliAvvisi() throws Exception {
        JavaFxTestSupport.suJavaFx(() -> {
            var ns = apri(List.of(new Sostituzione(A, List.of(new Candidato(8, "Luca"), new Candidato(9, "Eva"))),
                    new Sostituzione(B, List.of(new Candidato(5, "Anna")))), List.of("Riposo insufficiente")).getNamespace();
            var pulsante = (Button) ns.get("approva");
            var selettori = ((VBox) ns.get("selettori")).getChildren().stream()
                    .filter(n -> n instanceof ComboBox<?>).map(n -> (ComboBox<?>) n).toList();
            assertEquals(1, selettori.size());
            assertTrue(pulsante.isDisabled());
            selettori.getFirst().getSelectionModel().select(1);
            assertTrue(pulsante.isDisabled());
            ((CheckBox) ns.get("conferma")).fire();
            assertFalse(pulsante.isDisabled());
            return null;
        });
    }

    @Test void unicoIdoneoMostratoPerNomeSenzaRichiedereUnaScelta() throws Exception {
        JavaFxTestSupport.suJavaFx(() -> {
            var ns = apri(List.of(new Sostituzione(A, List.of(new Candidato(8, "Luca")))), List.of()).getNamespace();
            var righe = ((VBox) ns.get("selettori")).getChildren();
            assertTrue(righe.stream().noneMatch(n -> n instanceof ComboBox<?>));
            assertTrue(righe.stream().anyMatch(n -> n instanceof Label l && l.getText().contains("Luca")));
            assertFalse(((Button) ns.get("approva")).isDisabled());
            return null;
        });
    }

    @Test void nessunSostitutoBloccaApprovazioneEMotivoModificabile() throws Exception {
        JavaFxTestSupport.suJavaFx(() -> {
            var ns = apri(List.of(new Sostituzione(A, List.of())), List.of()).getNamespace();
            assertTrue(((Button) ns.get("approva")).isDisabled());
            var motivo = (TextArea) ns.get("motivo");
            assertTrue(motivo.getText().contains("full-time"));
            var rifiuta = (Button) ns.get("rifiuta");
            assertFalse(rifiuta.isDisabled());
            motivo.setText("   ");
            assertTrue(rifiuta.isDisabled());
            motivo.setText("Scegli un altro collega");
            assertFalse(rifiuta.isDisabled());
            return null;
        });
    }
}
