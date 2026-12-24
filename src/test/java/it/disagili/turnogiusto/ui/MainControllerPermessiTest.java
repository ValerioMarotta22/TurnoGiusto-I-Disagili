package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.controller.MainController;
import it.disagili.turnogiusto.model.TipoUtente;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.service.SessioneUtente;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.lang.reflect.Method;
import java.util.List;

import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Chi vede cosa nella finestra principale. E' il test del motivo per cui esiste il login:
 * un dipendente non deve poter arrivare alla creazione dei turni, ne' dal menu ne' in altro modo.
 */
@ExtendWith(JavaFxTestSupport.class)
class MainControllerPermessiTest {

    private static final Utente TITOLARE = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private static final Utente PART_TIME = new Utente(2, "sara.neri", TipoUtente.DIPENDENTE, 4, "Sara Neri", true);
    private static final Utente TEMPO_PIENO = new Utente(3, "anna.gialli", TipoUtente.DIPENDENTE, 5, "Anna Gialli", false);

    private BorderPane radice;
    private MainController controller;
    private final java.util.List<Runnable> lavoriCaposala = new java.util.ArrayList<>();
    private boolean incaricoValido;
    private boolean erroreCaposala;

    @AfterEach
    void esci() {
        SessioneUtente.esci();
    }

    // apre la finestra principale come la aprirebbe l'applicazione dopo l'accesso (utente null = nessun accesso)
    private void apriComplessivamente(Utente utente) throws Exception {
        SessioneUtente.esci();
        if (utente != null) {
            SessioneUtente.accedi(utente);
        }
        suJavaFx(() -> {
            FXMLLoader caricatore = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/main-view.fxml"));
            caricatore.setControllerFactory(tipo -> new MainController(
                    new it.disagili.turnogiusto.service.GestioneCaposalaService() {
                        @Override public boolean puoVedereGestioneCaposala(Utente corrente) throws java.sql.SQLException {
                            if (erroreCaposala) throw new java.sql.SQLException("Errore simulato");
                            return incaricoValido;
                        }
                    }, lavoriCaposala::add));
            radice = caricatore.load();
            controller = caricatore.getController();
            return null;
        });
    }

    private List<String> menu() throws Exception {
        return suJavaFx(() -> ((MenuBar) radice.getTop()).getMenus().stream().map(Menu::getText).toList());
    }

    private void completaVerificaCaposala() throws Exception {
        lavoriCaposala.removeFirst().run();
        suJavaFx(() -> null);
    }

    @Test
    void clicDuranteLaVerificaAttendeIlRisultatoSenzaDuplicareLaLettura() throws Exception {
        incaricoValido = true;
        apriComplessivamente(TEMPO_PIENO);
        provaAdAprire("apriGestioneCaposala");
        assertEquals(1, lavoriCaposala.size());
        completaVerificaCaposala();
        assertNotNull(suJavaFx(() -> radice.lookup("#codice")));
    }

    @Test
    void menuCaposalaRichiedeIncaricoEAperturaRicontrollaLaScadenza() throws Exception {
        incaricoValido = true;
        apriComplessivamente(TEMPO_PIENO);
        assertFalse(menu().contains("Gestione caposala"));
        completaVerificaCaposala();
        assertTrue(menu().contains("Gestione caposala"));
        provaAdAprire("apriGestioneCaposala");
        completaVerificaCaposala();
        assertNotNull(suJavaFx(() -> radice.lookup("#codice")));
        incaricoValido = false;
        suJavaFx(() -> {
            var metodo = MainController.class.getDeclaredMethod("apriGestioneCaposala");
            metodo.setAccessible(true); metodo.invoke(controller); return null;
        });
        completaVerificaCaposala();
        assertFalse(menu().contains("Gestione caposala"));
        assertNull(suJavaFx(() -> radice.lookup("#codice")));
    }

    @Test
    void erroreDatabaseOCambioSessioneNonMostranoIlMenuCaposala() throws Exception {
        erroreCaposala = true;
        apriComplessivamente(TEMPO_PIENO);
        completaVerificaCaposala();
        assertFalse(menu().contains("Gestione caposala"));
        erroreCaposala = false;
        incaricoValido = true;
        apriComplessivamente(TEMPO_PIENO);
        SessioneUtente.esci();
        completaVerificaCaposala();
        assertFalse(menu().contains("Gestione caposala"));
    }

    // prova ad aprire una sezione chiamando direttamente il gestore del menu (come farebbe un clic)
    private String provaAdAprire(String gestore) throws Exception {
        return suJavaFx(() -> {
            Method metodo = MainController.class.getDeclaredMethod(gestore);
            metodo.setAccessible(true);
            metodo.invoke(controller);
            StackPane contenuto = (StackPane) radice.lookup("#contenuto");
            assertEquals(1, contenuto.getChildren().size());
            return contenuto.getChildren().get(0) instanceof Label etichetta ? etichetta.getText() : "SCHERMATA APERTA";
        });
    }

    @Test
    void ilTitolareVedeLeSezioniDiGestione() throws Exception {
        apriComplessivamente(TITOLARE);

        assertEquals(List.of("Dipendenti", "Disponibilità", "Fabbisogno", "Turni", "Richieste ferie e permessi", "Certificati medici", "Account"), menu());
        // Nel menu Turni ci sono generazione, modifica, sostituzioni e confronto.
        int voci = suJavaFx(() -> ((MenuBar) radice.getTop()).getMenus().stream()
                .filter(m -> m.getText().equals("Turni")).findFirst().orElseThrow().getItems().size());
        assertEquals(4, voci);
        suJavaFx(() -> {
            var turni = ((MenuBar) radice.getTop()).getMenus().stream()
                    .filter(m -> m.getText().equals("Turni")).findFirst().orElseThrow();
            turni.getItems().stream().filter(v -> "Sostituzioni".equals(v.getText()))
                    .findFirst().orElseThrow().fire();
            // Il contenuto scorrevole viene montato quando JavaFX applica lo stile alla scena.
            new javafx.scene.Scene(radice, 1000, 700);
            radice.applyCss();
            assertNotNull(radice.lookup("#tabellaSostituzioni"));
            return null;
        });
    }

    @Test
    void ilDipendentePartTimeVedeSoloIlSuoMenu() throws Exception {
        apriComplessivamente(PART_TIME);

        assertEquals(List.of("Richieste certificati", "I miei turni", "Le mie disponibilità", "Le mie richieste", "Account"), menu());
    }

    @Test
    void ilDipendenteATempoPienoVedeSoloITuoiTurni() throws Exception {
        apriComplessivamente(TEMPO_PIENO);

        assertEquals(List.of("Richieste certificati", "I miei turni", "Le mie richieste", "Account"), menu());
    }

    @Test
    void ilDipendenteNonVedeLaCreazioneDeiTurni() throws Exception {
        for (Utente dipendente : new Utente[]{PART_TIME, TEMPO_PIENO}) {
            apriComplessivamente(dipendente);

            List<String> voci = menu();
            assertFalse(voci.contains("Turni"));
            assertFalse(voci.contains("Dipendenti"));
            assertFalse(voci.contains("Fabbisogno"));
        }
    }

    @Test
    void ilDipendenteNonPuoAprireUnaSezioneVietataNemmenoSeLaRichiamaDirettamente() throws Exception {
        // anche senza la voce di menu, il controllo viene rifatto prima di aprire la schermata
        for (Utente dipendente : new Utente[]{PART_TIME, TEMPO_PIENO}) {
            apriComplessivamente(dipendente);

            for (String gestore : List.of("apriGenerazioneTurni", "apriModificaPiano", "apriDipendenti",
                    "apriFabbisogno", "apriDisponibilita", "apriConfrontoEquita", "apriValutazioneRichieste",
                    "apriValidazioneCertificati", "apriSostituzioni")) {
                assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire(gestore), gestore);
            }
        }
    }

    @Test
    void ilDipendenteATempoPienoNonPuoGestireDisponibilita() throws Exception {
        apriComplessivamente(TEMPO_PIENO);

        assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire("apriLeMieDisponibilita"));
    }

    @Test
    void ilTitolareNonHaLePagineDelDipendente() throws Exception {
        apriComplessivamente(TITOLARE);

        assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire("apriMieiTurni"));
        assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire("apriLeMieRichieste"));
        assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire("apriLeMieDisponibilita"));
    }

    @Test
    void senzaAccessoNonSiApreNienteEIlMenuHaSoloLAccount() throws Exception {
        apriComplessivamente(null);

        assertEquals(List.of("Account"), menu());
        // il benvenuto si legge prima di aprire altro: dopo un tentativo l'area centrale cambia contenuto
        assertTrue(suJavaFx(() -> ((Label) radice.lookup("#benvenuto")).getText()).contains("Accesso non effettuato"));
        assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire("apriGenerazioneTurni"));
        assertEquals("Non hai i permessi per aprire questa sezione.", provaAdAprire("apriMieiTurni"));
    }

    @Test
    void ilMenuAccountDiceChiECollegato() throws Exception {
        apriComplessivamente(PART_TIME);

        String testo = suJavaFx(() -> ((MenuBar) radice.getTop()).getMenus().stream()
                .filter(m -> m.getText().equals("Account")).findFirst().orElseThrow().getItems().get(0).getText());
        assertEquals("Collegato come Sara Neri (Dipendente)", testo);
        assertTrue(suJavaFx(() -> ((Label) radice.lookup("#benvenuto")).getText()).contains("Benvenuto, Sara Neri"));
    }

    @Test
    void uscireSvuotaLaSessione() throws Exception {
        apriComplessivamente(TITOLARE);
        assertTrue(SessioneUtente.corrente().isPresent());

        suJavaFx(() -> {
            Method esci = MainController.class.getDeclaredMethod("onEsci");
            esci.setAccessible(true);
            esci.invoke(controller);
            return null;
        });

        assertTrue(SessioneUtente.corrente().isEmpty());
    }
}
