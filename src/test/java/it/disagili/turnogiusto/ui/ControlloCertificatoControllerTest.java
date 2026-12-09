package it.disagili.turnogiusto.ui;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.CertificatiCaposalaRepository.*;
import it.disagili.turnogiusto.service.GestioneCaposalaService;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static it.disagili.turnogiusto.ui.JavaFxTestSupport.suJavaFx;
import static org.junit.jupiter.api.Assertions.*;

/** FXML vero e Task controllati: nessun database, file PDF o finestra esterna. */
@ExtendWith(JavaFxTestSupport.class)
class ControlloCertificatoControllerTest {
    static final Utente ANNA = new Utente(100,"anna",TipoUtente.DIPENDENTE,5,"Anna",false);
    static final LocalDate GIORNO = LocalDate.of(2026,12,10);

    static class Vista {
        Utente utente = ANNA;
        boolean commentabile = true, erroreLettura;
        Exception erroreInvio;
        int invii;
        String testoRicevuto;
        final List<Runnable> lavori = new ArrayList<>();
        final List<Commento> note = new ArrayList<>(List.of(new Commento(6,"Luca",GIORNO.minusDays(1),
                Servizio.CENA, GIORNO.atTime(8,0),"Prima nota")));
        FXMLLoader loader;
        ControlloCertificatoController controller;
        Button invia, aggiorna, scarica;
        TextArea testo;
        Label messaggio;
        ListView<Commento> commenti;
        void apri() throws Exception {
            suJavaFx(() -> {
                var service = new GestioneCaposalaService() {
                    @Override public Dettaglio dettaglioCertificato(Utente u,String codice,int id) throws SQLException {
                        assertEquals(ANNA,u); assertEquals("CODICE",codice); assertEquals(42,id);
                        if (erroreLettura) throw new SQLException("dati SQL riservati");
                        return new Dettaglio(new Riepilogo(42,"Mario","Certificato",GIORNO,GIORNO),
                                "a.pdf",new byte[]{1,2},commentabile,note);
                    }
                    @Override public void commenta(Utente u,String codice,int id,String testo) throws SQLException {
                        assertEquals(ANNA,u); assertEquals("CODICE",codice); assertEquals(42,id);
                        invii++; testoRicevuto = testo;
                        if (erroreInvio instanceof SQLException sql) throw sql;
                        if (erroreInvio instanceof RuntimeException runtime) throw runtime;
                        note.add(new Commento(5,"Anna",GIORNO,Servizio.PRANZO,GIORNO.atTime(10,0),testo));
                    }
                };
                controller = new ControlloCertificatoController(service,()->utente,lavori::add,"CODICE",42);
                loader = new FXMLLoader(getClass().getResource("/it/disagili/turnogiusto/ui/controllo-certificato-view.fxml"));
                loader.setControllerFactory(t -> controller); loader.load();
                invia = (Button)loader.getNamespace().get("invia");
                scarica = (Button)loader.getNamespace().get("scarica");
                aggiorna = (Button)loader.getNamespace().get("aggiorna");
                testo = (TextArea)loader.getNamespace().get("nuovoCommento");
                messaggio = (Label)loader.getNamespace().get("messaggio");
                commenti = (ListView<Commento>)loader.getNamespace().get("commenti");
                return null;
            });
        }
        void completa() throws Exception { lavori.removeFirst().run(); suJavaFx(() -> null); }
        void scriviEInvia() throws Exception {
            suJavaFx(() -> { testo.setText("Nota di Anna"); invia.fire(); return null; });
        }
    }

    @Test void consultazioneMostraNoteEAutoriSenzaRichiedereCommentoOStato() throws Exception {
        var v = new Vista(); v.apri(); v.completa();
        suJavaFx(() -> {
            assertEquals(1,v.commenti.getItems().size());
            assertEquals("Luca",v.commenti.getItems().getFirst().autore());
            assertFalse(v.scarica.isDisabled());
            assertFalse(v.loader.getNamespace().containsKey("stato"));
            v.invia.fire();
            assertEquals(0,v.invii); assertTrue(v.lavori.isEmpty());
            return null;
        });
    }

    @Test void salvaUnaSolaVoltaESvuotaIlTestoSoloDopoIlCommit() throws Exception {
        var v = new Vista(); v.apri(); v.completa(); v.scriviEInvia();
        suJavaFx(() -> {
            assertTrue(v.controller.inCorso()); assertTrue(v.invia.isDisabled());
            assertEquals("Nota di Anna",v.testo.getText());
            v.invia.fire(); assertEquals(1,v.lavori.size()); return null;
        });
        v.completa(); // commit simulato, poi viene richiesto l'aggiornamento
        v.completa();
        suJavaFx(() -> {
            assertEquals(1,v.invii); assertEquals("Nota di Anna",v.testoRicevuto);
            assertEquals("",v.testo.getText()); assertEquals(2,v.commenti.getItems().size());
            assertTrue(v.messaggio.getText().startsWith("Commento salvato.")); return null;
        });
    }

    @Test void erroreConservaTestoENonRivelaSql() throws Exception {
        var v = new Vista(); v.apri(); v.completa();
        v.erroreInvio = new SQLException("password o SQL riservati");
        v.scriviEInvia(); v.completa();
        suJavaFx(() -> {
            assertEquals("Nota di Anna",v.testo.getText());
            assertFalse(v.messaggio.getText().contains("SQL"));
            assertTrue(v.messaggio.getText().contains("prima di riprovare")); return null;
        });
    }

    @Test void validatoRestaConsultabileMaNonCommentabile() throws Exception {
        var v = new Vista(); v.commentabile = false; v.apri(); v.completa();
        suJavaFx(() -> {
            assertTrue(v.invia.isDisabled()); assertTrue(v.testo.isDisabled());
            assertFalse(v.scarica.isDisabled()); assertEquals(1,v.commenti.getItems().size());
            assertFalse(v.messaggio.getText().contains("VALIDATO")); return null;
        });
    }

    @Test void validazioneDuranteScritturaMostraRifiutoEConservaBozza() throws Exception {
        var v = new Vista(); v.apri(); v.completa();
        v.erroreInvio = new IllegalArgumentException("Il documento non ammette piu commenti.");
        v.scriviEInvia(); v.completa();
        suJavaFx(() -> {
            assertEquals("Nota di Anna",v.testo.getText());
            assertEquals("Il documento non ammette piu commenti.",v.messaggio.getText()); return null;
        });
    }

    @Test void sessioneCambiataDuranteLetturaNonMostraDati() throws Exception {
        var v = new Vista(); v.apri(); v.utente = null; v.completa();
        suJavaFx(() -> {
            assertTrue(v.commenti.getItems().isEmpty()); assertTrue(v.scarica.isDisabled());
            assertTrue(v.invia.isDisabled()); assertTrue(v.messaggio.getText().contains("Sessione cambiata")); return null;
        });
    }

    @Test void letturaFallitaDopoCommitNonInvitaAInviareDiNuovo() throws Exception {
        var v = new Vista(); v.apri(); v.completa(); v.scriviEInvia(); v.completa();
        v.erroreLettura = true; v.completa();
        suJavaFx(() -> {
            assertTrue(v.messaggio.getText().startsWith("Commento salvato."));
            assertEquals("",v.testo.getText()); assertTrue(v.invia.isDisabled()); return null;
        });
    }
}
