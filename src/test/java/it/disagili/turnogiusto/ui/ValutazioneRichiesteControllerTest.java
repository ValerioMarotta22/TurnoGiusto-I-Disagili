package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.ValutazioneRichiesteService;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;

@ExtendWith(JavaFxTestSupport.class)
class ValutazioneRichiesteControllerTest {
    @Test void approvaERifiutaLaSelezioneConNotaEDisabilitaLeRichiesteGiaValutate() throws Exception {
        for (StatoRichiestaAssenza esito : List.of(StatoRichiestaAssenza.APPROVATA, StatoRichiestaAssenza.RIFIUTATA)) {
            var inizio = LocalDateTime.of(2027, 1, 10, 0, 0);
            var richiesta = new AtomicReference<>(new RichiestaAssenza(42, 7, "Mario Test", TipoAssenza.FERIE,
                    inizio, inizio.plusDays(2), "Vacanza", StatoRichiestaAssenza.IN_ATTESA, ""));
            var service = new ValutazioneRichiesteService() {
                @Override public List<RichiestaAssenza> richieste(Utente utente) { return List.of(richiesta.get()); }
                @Override public void valuta(Utente utente, int id, StatoRichiestaAssenza stato, String nota) {
                    assertEquals(42, id);
                    assertEquals(esito, stato);
                    assertEquals("Risposta al dipendente", nota);
                    richiesta.set(new RichiestaAssenza(42, 7, "Mario Test", TipoAssenza.FERIE,
                            inizio, inizio.plusDays(2), "Vacanza", stato, nota));
                }
            };
            suJavaFx(() -> {
                var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/valutazione-richieste-view.fxml"));
                loader.setControllerFactory(c -> new ValutazioneRichiesteController(service,
                        new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false)));
                Parent vista = loader.load();
                TableView<?> tabella = (TableView<?>) vista.lookup("#tabella");
                Button approva = (Button) vista.lookup("#approva");
                Button rifiuta = (Button) vista.lookup("#rifiuta");
                assertTrue(approva.isDisabled());
                tabella.getSelectionModel().selectFirst();
                assertFalse(approva.isDisabled());
                ((TextArea) vista.lookup("#nota")).setText("Risposta al dipendente");
                (esito == StatoRichiestaAssenza.APPROVATA ? approva : rifiuta).fire();
                assertEquals(esito, richiesta.get().stato());
                assertTrue(((Label) vista.lookup("#messaggio")).getText().contains(esito.toString()));
                tabella.getSelectionModel().selectFirst();
                assertTrue(approva.isDisabled());
                assertTrue(rifiuta.isDisabled());
                return null;
            });
        }
    }

    @Test void unDipendenteNonPuoAprireLaSchermataDirettamente() throws Exception {
        suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/valutazione-richieste-view.fxml"));
            loader.setControllerFactory(c -> new ValutazioneRichiesteController(new ValutazioneRichiesteService() {
                @Override public List<RichiestaAssenza> richieste(Utente u) {
                    fail("Non deve leggere dati di altri dipendenti");
                    return List.of();
                }
            }, new Utente(2, "dipendente", TipoUtente.DIPENDENTE, 7, "Dipendente", false)));
            Parent vista = loader.load();
            assertTrue(((Button) vista.lookup("#aggiorna")).isDisabled());
            assertTrue(((Button) vista.lookup("#approva")).isDisabled());
            assertTrue(((Button) vista.lookup("#rifiuta")).isDisabled());
            return null;
        });
    }
}
