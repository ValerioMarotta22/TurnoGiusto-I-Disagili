package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.*;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.sql.SQLException;
import java.time.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;

@ExtendWith(JavaFxTestSupport.class)
class ValutazioneRichiesteControllerTest {
    private final Utente titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private final LocalDateTime inizio = LocalDateTime.of(2027, 1, 11, 0, 0);

    @Test void approvaERifiutaConNotaDopoLaSimulazioneESvuotaLeAnteprime() throws Exception {
        for (var stato : List.of(StatoRichiestaAssenza.APPROVATA, StatoRichiestaAssenza.RIFIUTATA)) {
            var richiesta = new AtomicReference<>(richiesta());
            var service = new ValutazioneRichiesteService() {
                @Override public List<RichiestaAssenza> richieste(Utente u) {
                    assertFalse(Platform.isFxApplicationThread());
                    return List.of(richiesta.get());
                }
                @Override public void valuta(Utente u, RichiestaAssenza vista, StatoRichiestaAssenza esito, String nota) {
                    assertFalse(Platform.isFxApplicationThread());
                    assertEquals(richiesta.get(), vista);
                    assertEquals(stato, esito);
                    assertEquals("Risposta al dipendente", nota);
                    richiesta.set(new RichiestaAssenza(42, 7, "Mario Test", TipoAssenza.FERIE,
                            inizio, inizio.plusDays(2), "Vacanza", esito, nota));
                }
            };
            Parent vista = carica(service, copertura(CoperturaRichiestaService.Stato.COPERTO), titolare);
            attendiLibera(vista);
            seleziona(vista);
            attendiLibera(vista);
            suJavaFx(() -> {
                assertFalse(button(vista, "approva").isDisabled());
                assertTrue(label(vista, "copertura").getText().contains("copribile"));
                ((TextArea) vista.lookup("#nota")).setText("Risposta al dipendente");
                button(vista, stato == StatoRichiestaAssenza.APPROVATA ? "approva" : "rifiuta").fire();
                assertTrue(button(vista, "approva").isDisabled());
                return null;
            });
            attendiLibera(vista);
            suJavaFx(() -> {
                assertEquals(stato, richiesta.get().stato());
                assertTrue(label(vista, "messaggio").getText().contains(stato.toString()));
                ((TableView<?>) vista.lookup("#tabella")).getSelectionModel().selectFirst();
                assertTrue(button(vista, "approva").isDisabled());
                assertTrue(button(vista, "rifiuta").isDisabled());
                return null;
            });
        }
    }

    @Test void unaSimulazioneLentaNonBloccaIlThreadGraficoENonConsenteDoppieOperazioni() throws Exception {
        CountDownLatch avviata = new CountDownLatch(1), sblocca = new CountDownLatch(1);
        var calcolo = new CoperturaRichiestaService() {
            @Override public Esito verifica(Utente u, RichiestaAssenza r) {
                assertFalse(Platform.isFxApplicationThread());
                avviata.countDown();
                try { assertTrue(sblocca.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new RuntimeException(e); }
                return risultato(Stato.NON_COPERTO);
            }
        };
        Parent vista = carica(elenco(), calcolo, titolare);
        attendiLibera(vista);
        seleziona(vista);
        try {
            assertTrue(avviata.await(5, TimeUnit.SECONDS));
            suJavaFx(() -> {
                assertTrue(label(vista, "copertura").getText().contains("in corso"));
                assertTrue(button(vista, "approva").isDisabled());
                assertTrue(button(vista, "verificaCopertura").isDisabled());
                // Questo evento viene eseguito PRIMA di sbloccare il calcolo.
                label(vista, "messaggio").setText("Interfaccia reattiva");
                return null;
            });
        } finally { sblocca.countDown(); }
        attendiLibera(vista);
        suJavaFx(() -> {
            assertTrue(label(vista, "copertura").getStyle().contains("#fde8e8"));
            assertFalse(button(vista, "approva").isDisabled()); // L'avviso informa, decide il titolare.
            return null;
        });
    }

    @Test void erroreDiCalcoloNonMostraVerdeEIlPulsantePermetteDiRiprovare() throws Exception {
        AtomicInteger tentativi = new AtomicInteger();
        Parent vista = carica(elenco(), new CoperturaRichiestaService() {
            @Override public Esito verifica(Utente u, RichiestaAssenza r) throws SQLException {
                if (tentativi.incrementAndGet() == 1) throw new SQLException("offline");
                return risultato(Stato.DA_VERIFICARE);
            }
        }, titolare);
        attendiLibera(vista);
        seleziona(vista);
        attendiLibera(vista);
        suJavaFx(() -> {
            assertTrue(button(vista, "approva").isDisabled());
            assertTrue(label(vista, "copertura").getText().contains("non verificata"));
            button(vista, "verificaCopertura").fire();
            return null;
        });
        attendiLibera(vista);
        suJavaFx(() -> {
            assertTrue(label(vista, "copertura").getStyle().contains("#fff3cd"));
            assertFalse(button(vista, "approva").isDisabled());
            button(vista, "aggiorna").fire();
            return null;
        });
        attendiLibera(vista);
        suJavaFx(() -> {
            assertTrue(label(vista, "copertura").getText().contains("Seleziona"));
            assertTrue(button(vista, "approva").isDisabled());
            return null;
        });
    }

    @Test void unDipendenteNonPuoAprireLaSchermataDirettamente() throws Exception {
        Parent vista = carica(new ValutazioneRichiesteService() {
            @Override public List<RichiestaAssenza> richieste(Utente u) { fail("Accesso vietato"); return List.of(); }
        }, copertura(CoperturaRichiestaService.Stato.COPERTO),
                new Utente(2, "dipendente", TipoUtente.DIPENDENTE, 7, "Dipendente", false));
        suJavaFx(() -> {
            for (String id : List.of("aggiorna", "approva", "rifiuta", "verificaCopertura")) assertTrue(button(vista, id).isDisabled());
            return null;
        });
    }

    @Test void dettagliScorrevoliEPulsantiRestanoVisibiliNellaFinestra() throws Exception {
        Parent vista = carica(elenco(), copertura(CoperturaRichiestaService.Stato.NON_COPERTO), titolare);
        attendiLibera(vista);
        seleziona(vista);
        attendiLibera(vista);
        suJavaFx(() -> {
            vista.applyCss();
            vista.layout();
            for (String id : List.of("approva", "rifiuta", "aggiorna", "verificaCopertura")) {
                Button pulsante = button(vista, id);
                var area = pulsante.localToScene(pulsante.getBoundsInLocal());
                assertTrue(area.getMinY() >= 0 && area.getMaxY() <= vista.getScene().getHeight(), id);
                assertTrue(pulsante.getHeight() >= pulsante.minHeight(-1), id);
            }
            assertTrue(((TableView<?>) vista.lookup("#tabella")).getHeight() >= 120);
            var immagine = vista.snapshot(null, null);
            var copia = new java.awt.image.BufferedImage((int) immagine.getWidth(), (int) immagine.getHeight(),
                    java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < copia.getHeight(); y++) for (int x = 0; x < copia.getWidth(); x++)
                copia.setRGB(x, y, immagine.getPixelReader().getArgb(x, y));
            javax.imageio.ImageIO.write(copia, "png", new java.io.File("target/us11-copertura.png"));
            return null;
        });
    }

    private RichiestaAssenza richiesta() {
        return new RichiestaAssenza(42, 7, "Mario Test", TipoAssenza.FERIE, inizio, inizio.plusDays(2), "Vacanza", StatoRichiestaAssenza.IN_ATTESA, "");
    }
    private ValutazioneRichiesteService elenco() {
        return new ValutazioneRichiesteService() {
            @Override public List<RichiestaAssenza> richieste(Utente u) { return List.of(richiesta()); }
        };
    }
    private CoperturaRichiestaService copertura(CoperturaRichiestaService.Stato stato) {
        return new CoperturaRichiestaService() {
            @Override public Esito verifica(Utente u, RichiestaAssenza r) { return risultato(stato); }
        };
    }
    private CoperturaRichiestaService.Esito risultato(CoperturaRichiestaService.Stato stato) {
        return new CoperturaRichiestaService.Esito(List.of(new CoperturaRichiestaService.Settimana(
                inizio.toLocalDate(), stato, true, 1, List.of("Dettagli della simulazione"))));
    }
    private Parent carica(ValutazioneRichiesteService service, CoperturaRichiestaService copertura, Utente u) throws Exception {
        return suJavaFx(() -> {
            var loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/valutazione-richieste-view.fxml"));
            loader.setControllerFactory(c -> new ValutazioneRichiesteController(service, u, copertura));
            Parent vista = loader.load();
            new javafx.scene.Scene(vista, 1100, 750);
            vista.applyCss();
            vista.layout();
            return vista;
        });
    }
    private void seleziona(Parent vista) throws Exception {
        suJavaFx(() -> { ((TableView<?>) vista.lookup("#tabella")).getSelectionModel().selectFirst(); return null; });
    }
    private void attendiLibera(Parent vista) throws Exception {
        long fine = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (suJavaFx(() -> button(vista, "aggiorna").isDisabled())) {
            if (System.nanoTime() > fine) fail("Operazione non conclusa");
            Thread.sleep(10);
        }
    }
    private Button button(Parent vista, String id) { return (Button) vista.lookup("#" + id); }
    private Label label(Parent vista, String id) { return (Label) vista.lookup("#" + id); }
}
