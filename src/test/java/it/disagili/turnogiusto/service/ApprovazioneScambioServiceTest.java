package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.math.BigDecimal;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository;
import it.disagili.turnogiusto.repository.RichiestaScambioRepository.Dati;

import static it.disagili.turnogiusto.model.StatoScambio.*;
import static org.junit.jupiter.api.Assertions.*;

/** US12. Prove in memoria della decisione, indipendenti da database e interfaccia. */
class ApprovazioneScambioServiceTest {
    private static final LocalDateTime INVIO = LocalDateTime.of(2026, 12, 21, 9, 0);
    private static final LocalDateTime DECISIONE = INVIO.plusHours(1);
    private static final RiferimentoTurno PRANZO = new RiferimentoTurno(
            Servizio.PRANZO, Ruolo.CAMERIERE, INVIO.plusDays(1).withHour(11).withMinute(30),
            INVIO.plusDays(1).withHour(16));
    private static final RiferimentoTurno CENA = new RiferimentoTurno(
            Servizio.CENA, Ruolo.CAMERIERE, INVIO.plusDays(2).withHour(18),
            INVIO.plusDays(3).withHour(0).withMinute(30));
    private final ApprovazioneScambioService service = new ApprovazioneScambioService();

    private RichiestaScambio richiesta(StatoScambio stato) {
        return new RichiestaScambio(17, 5, 8, PRANZO, CENA, stato, INVIO,
                "Impegno personale", null, null, null);
    }

    // US23 ha già verificato il codice. Qui isoliamo il filtro sul servizio della richiesta.
    @Test void competeSoloAlServizioDelRichiedente() {
        var r = richiesta(IN_ATTESA_CAPOSALA);
        var giorno = PRANZO.inizio().toLocalDate();
        assertTrue(service.appartieneAlServizio(r, new AccessoServizioCaposala("A", 9, giorno, Servizio.PRANZO)));
        assertFalse(service.appartieneAlServizio(r, new AccessoServizioCaposala("B", 9, giorno, Servizio.CENA)));
        assertFalse(service.appartieneAlServizio(r, new AccessoServizioCaposala("C", 9, giorno.plusDays(1), Servizio.PRANZO)));
        assertFalse(service.appartieneAlServizio(r, new AccessoServizioCaposala("D", 10,
                CENA.inizio().toLocalDate(), Servizio.CENA)));
    }

    @Test void ilServizioCorrettoNonBastaSeLaRichiestaNonAttendeIlCaposala() {
        var accesso = new AccessoServizioCaposala("A", 9, PRANZO.inizio().toLocalDate(), Servizio.PRANZO);
        for (var stato : List.of(IN_ATTESA_COLLEGA, IN_ATTESA_TITOLARE, ANNULLATO, SCADUTO, RIFIUTATO_COLLEGA)) {
            assertFalse(service.appartieneAlServizio(richiesta(stato), accesso), stato.name());
        }
        var conclusa = service.preparaRifiuto(richiesta(IN_ATTESA_CAPOSALA), 42, "Motivo", DECISIONE);
        assertFalse(service.appartieneAlServizio(conclusa, accesso));
    }

    @Test void laCenaDelRichiedenteRestaNelGiornoDiInizioAncheDopoMezzanotte() {
        var r = new RichiestaScambio(18, 8, 5, CENA, PRANZO, IN_ATTESA_CAPOSALA,
                INVIO, null, null, null, null);
        assertTrue(service.appartieneAlServizio(r, new AccessoServizioCaposala("A", 10,
                CENA.inizio().toLocalDate(), Servizio.CENA)));
        assertFalse(service.appartieneAlServizio(r, new AccessoServizioCaposala("B", 10,
                CENA.fine().toLocalDate(), Servizio.CENA)));
    }

    // Il 5 scambia il pranzo con la cena dell'8. I colleghi 9 e 10 restano in servizio.
    private PianoSettimanale pianoConIncarichi(int capoPranzo, int capoCena) {
        var pranzo = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, PRANZO.inizio(), PRANZO.fine(), 2,
                List.of(new AssegnazioneTurno(5, PRANZO.inizio(), PRANZO.fine()),
                        new AssegnazioneTurno(9, PRANZO.inizio(), PRANZO.fine())));
        var cena = new Turno(Servizio.CENA, Ruolo.CAMERIERE, CENA.inizio(), CENA.fine(), 2,
                List.of(new AssegnazioneTurno(8, CENA.inizio(), CENA.fine()),
                        new AssegnazioneTurno(10, CENA.inizio(), CENA.fine())));
        return new PianoSettimanale(INVIO.toLocalDate(), List.of(pranzo, cena), List.of(
                new AssegnazioneCaposala(PRANZO.inizio().toLocalDate(), Servizio.PRANZO, capoPranzo),
                new AssegnazioneCaposala(CENA.inizio().toLocalDate(), Servizio.CENA, capoCena)));
    }

    // Il contratto del giorno viene riletto anche per chi entra nel servizio.
    private Dati dati(PianoSettimanale piano, List<Integer> partTime, List<Assenza> assenze) {
        var persone = List.of(5, 8, 9, 10).stream().map(id ->
                new Dipendente(id, "Nome", "Persona " + id, Ruolo.CAMERIERE, null)).toList();
        var contratti = persone.stream().map(d -> new Contratto(d.getId(),
                partTime.contains(d.getId()) ? TipoContratto.PART_TIME : TipoContratto.FULL_TIME,
                partTime.contains(d.getId()) ? 20 : 40, BigDecimal.TEN, INVIO.toLocalDate())).toList();
        return new Dati(richiesta(IN_ATTESA_TITOLARE), piano, List.of(), persone, contratti, assenze);
    }

    @Test void ilTitolarePuoScegliereIlCameriereEntranteOppureQuelloRimasto() {
        var dati = dati(pianoConIncarichi(5, 10), List.of(), List.of());
        var vista = service.anteprima(dati);
        assertEquals(1, vista.sostituzioni().size());
        for (int id : List.of(8, 9)) {
            var nuovo = service.applicaScelte(dati, vista, Map.of(PRANZO, id));
            assertTrue(nuovo.caposala().contains(new AssegnazioneCaposala(PRANZO.inizio().toLocalDate(), Servizio.PRANZO, id)));
            assertTrue(nuovo.caposala().contains(dati.piano().caposala().get(1)));
            assertEquals(List.of(8, 9, 5, 10), nuovo.assegnazioni().stream().map(AssegnazioneTurno::dipendenteId).toList());
        }
        assertEquals(5, dati.piano().caposala().getFirst().dipendenteId());
        assertThrows(IllegalArgumentException.class, () -> service.applicaScelte(dati, vista, Map.of(PRANZO, 5)));
    }

    @Test void traDueCaposalaOccorronoDueScelteIndipendenti() {
        var dati = dati(pianoConIncarichi(5, 8), List.of(), List.of());
        var vista = service.anteprima(dati);
        assertEquals(2, vista.sostituzioni().size());
        assertThrows(IllegalArgumentException.class, () -> service.applicaScelte(dati, vista, Map.of(PRANZO, 9)));
        var nuovo = service.applicaScelte(dati, vista, Map.of(PRANZO, 9, CENA, 5));
        assertEquals(List.of(9, 5), nuovo.caposala().stream().map(AssegnazioneCaposala::dipendenteId).toList());
    }

    @Test void tuttiPartTimeImpedisconoAncheUnaConfermaForzata() {
        var dati = dati(pianoConIncarichi(5, 10), List.of(8, 9), List.of());
        var vista = service.anteprima(dati);
        assertTrue(vista.senzaSostituti());
        assertThrows(IllegalStateException.class, () -> service.applicaScelte(dati, vista, Map.of(PRANZO, 8)));
    }

    @Test void nonProponeUnCollegaAssenteDuranteIlServizio() {
        var assenza = new Assenza(9, PRANZO.inizio(), PRANZO.fine(), TipoAssenza.FERIE, 2);
        var dati = dati(pianoConIncarichi(5, 10), List.of(), List.of(assenza));
        var vista = service.anteprima(dati);
        assertEquals(List.of(8), vista.sostituzioni().getFirst().candidati().stream()
                .map(ApprovazioneScambioService.Candidato::id).toList());
    }

    @Test void unDipendenteNonPuoAprireLaCodaDelTitolare() {
        var utente = new Utente(42, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);
        var prova = new ApprovazioneScambioService(new VerificaScambioService(),
                new RichiestaScambioRepository(() -> fail("Non deve aprire il database")));
        assertThrows(SecurityException.class, () -> prova.apri(utente, 17));
    }

    // Il repository in memoria rende osservabili le scritture richieste dal service.
    // Le prove JDBC separate controllano commit e rollback.
    private static class Archivio extends RichiestaScambioRepository {
        Dati corrente;
        PianoSettimanale salvato;
        RichiestaScambio decisione;

        @Override public <T> T transazione(Operazione<T> op) throws java.sql.SQLException {
            return op.esegui(null);
        }
        @Override public Dati carica(java.sql.Connection c, int id) { return corrente; }
        // Questi scenari partono da una richiesta ancora valida. Le transizioni
        // automatiche sono verificate separatamente nelle prove del repository.
        @Override public StatoScambio aggiornaStato(java.sql.Connection c, LocalDateTime ora, int id,
                                                     AccessoServizioCaposala accesso) {
            assertNull(accesso);
            assertEquals(corrente.richiesta().id(), id);
            return null;
        }
        @Override public void aggiornaPiano(java.sql.Connection c, PianoSettimanale prima, PianoSettimanale dopo,
                                            RichiestaScambio r) { salvato = dopo; }
        @Override public void decidi(java.sql.Connection c, RichiestaScambio r, List<String> avvisi) { decisione = r; }
    }

    private final Utente titolare = new Utente(71, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private final java.time.Clock orologio = java.time.Clock.fixed(
            DECISIONE.toInstant(java.time.ZoneOffset.UTC), java.time.ZoneOffset.UTC);

    @Test void unicoFullTimeEntranteDiventaCaposalaSoloConApprovazione() throws Exception {
        var db = new Archivio();
        db.corrente = dati(pianoConIncarichi(5, 10), List.of(9), List.of());
        var prova = new ApprovazioneScambioService(new VerificaScambioService(), db, orologio);
        var vista = prova.apri(titolare, 17);
        assertNull(db.salvato);
        assertThrows(IllegalArgumentException.class, () -> prova.approva(titolare, vista, Map.of(PRANZO, 9), false));
        prova.approva(titolare, vista, Map.of(), false);
        assertTrue(db.salvato.caposala().contains(new AssegnazioneCaposala(PRANZO.inizio().toLocalDate(), Servizio.PRANZO, 8)));
        assertEquals(4, db.salvato.assegnazioni().size());
    }

    @Test void dueIncarichiAutomaticiNonRichiedonoScelteManuali() {
        var dati = dati(pianoConIncarichi(5, 8), List.of(9, 10), List.of());
        var nuovo = service.applicaScelte(dati, service.anteprima(dati), Map.of());
        assertEquals(List.of(8, 5), nuovo.caposala().stream().map(AssegnazioneCaposala::dipendenteId).toList());
    }

    @Test void seEntraUnPartTimeIlCollegaFullTimeRimastoRiceveLaNomina() {
        var dati = dati(pianoConIncarichi(5, 10), List.of(8), List.of());
        var nuovo = service.applicaScelte(dati, service.anteprima(dati), Map.of());
        assertTrue(nuovo.caposala().contains(new AssegnazioneCaposala(PRANZO.inizio().toLocalDate(), Servizio.PRANZO, 9)));
    }

    @Test void ilSalvataggioRiceveEntrambiITurniEIlNuovoIncarico() throws Exception {
        var db = new Archivio();
        db.corrente = dati(pianoConIncarichi(5, 10), List.of(), List.of());
        var prova = new ApprovazioneScambioService(new VerificaScambioService(), db, orologio);
        var vista = prova.apri(titolare, 17);
        prova.approva(titolare, vista, Map.of(PRANZO, 9), false);
        assertEquals(APPROVATO, db.decisione.stato());
        assertEquals(71, db.decisione.responsabileId());
        assertEquals(List.of(8, 9, 5, 10), db.salvato.assegnazioni().stream().map(AssegnazioneTurno::dipendenteId).toList());
        assertTrue(db.salvato.caposala().contains(new AssegnazioneCaposala(PRANZO.inizio().toLocalDate(), Servizio.PRANZO, 9)));
    }

    @Test void unCambioDiIncaricoDopoLAperturaImpedisceLaScrittura() throws Exception {
        var db = new Archivio();
        db.corrente = dati(pianoConIncarichi(5, 10), List.of(), List.of());
        var prova = new ApprovazioneScambioService(new VerificaScambioService(), db, orologio);
        var vista = prova.apri(titolare, 17);
        db.corrente = dati(pianoConIncarichi(5, 8), List.of(), List.of());
        assertThrows(IllegalStateException.class, () -> prova.approva(titolare, vista, Map.of(PRANZO, 9), true));
        assertNull(db.salvato);
        assertNull(db.decisione);
    }

    @Test void senzaFullTimeSiPuoSoloRifiutareELasciareIlPianoInvariato() throws Exception {
        var db = new Archivio();
        db.corrente = dati(pianoConIncarichi(5, 10), List.of(8, 9), List.of());
        var prova = new ApprovazioneScambioService(new VerificaScambioService(), db, orologio);
        var vista = prova.apri(titolare, 17);
        assertThrows(IllegalStateException.class, () -> prova.approva(titolare, vista, Map.of(PRANZO, 8), true));
        prova.rifiuta(titolare, vista.richiesta(), "Serve un collega full-time");
        assertNull(db.salvato);
        assertEquals(RIFIUTATO, db.decisione.stato());
        assertEquals("Serve un collega full-time", db.decisione.motivazioneRifiuto());
    }

    @Test void traDueCamerieriOrdinariDecideIlCaposala() {
        assertEquals(IN_ATTESA_CAPOSALA, service.determinaResponsabile(
                pianoConIncarichi(9, 10), richiesta(IN_ATTESA_COLLEGA)));
    }

    @Test void decideIlTitolareSeSoloIlRichiedenteECaposala() {
        assertEquals(IN_ATTESA_TITOLARE, service.determinaResponsabile(
                pianoConIncarichi(5, 10), richiesta(IN_ATTESA_COLLEGA)));
    }

    @Test void decideIlTitolareSeSoloIlDestinatarioECaposala() {
        assertEquals(IN_ATTESA_TITOLARE, service.determinaResponsabile(
                pianoConIncarichi(9, 8), richiesta(IN_ATTESA_COLLEGA)));
    }

    @Test void traDueCaposalaDecideIlTitolare() {
        assertEquals(IN_ATTESA_TITOLARE, service.determinaResponsabile(
                pianoConIncarichi(5, 8), richiesta(IN_ATTESA_COLLEGA)));
    }

    @Test void unIncaricoInUnAltroServizioNonCambiaIlResponsabile() {
        var base = pianoConIncarichi(9, 10);
        var giorno = PRANZO.inizio().toLocalDate();
        var altro = new Turno(Servizio.CENA, Ruolo.CAMERIERE, giorno.atTime(18, 0),
                giorno.plusDays(1).atTime(0, 30), 1, List.of(new AssegnazioneTurno(
                5, giorno.atTime(18, 0), giorno.plusDays(1).atTime(0, 30))));
        var piano = new PianoSettimanale(base.inizioSettimana(),
                List.of(base.turni().get(0), base.turni().get(1), altro),
                List.of(base.caposala().get(0), base.caposala().get(1),
                        new AssegnazioneCaposala(giorno, Servizio.CENA, 5)));
        assertEquals(IN_ATTESA_CAPOSALA, service.determinaResponsabile(piano, richiesta(IN_ATTESA_COLLEGA)));
    }

    @Test void ilControlloPreventivoRestituisceGliAvvisiSenzaDecidereLoScambio() {
        var proposta = richiesta(IN_ATTESA_CAPOSALA);
        var pranzo = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, PRANZO.inizio(), PRANZO.fine(), 1,
                List.of(new AssegnazioneTurno(5, PRANZO.inizio(), PRANZO.fine())));
        var cena = new Turno(Servizio.CENA, Ruolo.CAMERIERE, CENA.inizio(), CENA.fine(), 1,
                List.of(new AssegnazioneTurno(8, CENA.inizio(), CENA.fine())));
        var piano = new PianoSettimanale(INVIO.toLocalDate(), List.of(pranzo, cena));

        // Isoliamo il passaggio degli avvisi. Le regole reali sono già provate in VerificaScambioServiceTest.
        var attesi = List.of("Riposo insufficiente", "Monte ore superato");
        var verifica = new VerificaScambioService((lunedi, assegnazioni, confinanti, contratti) -> {
            assertEquals(List.of(new AssegnazioneTurno(8, PRANZO.inizio(), PRANZO.fine()),
                    new AssegnazioneTurno(5, CENA.inizio(), CENA.fine())), assegnazioni);
            return attesi;
        });
        var anteprima = new ApprovazioneScambioService(verifica);

        assertEquals(attesi, anteprima.verificaPrimaDiApprovare(proposta, piano, List.of(), List.of()));
        assertEquals(IN_ATTESA_CAPOSALA, proposta.stato());
        assertNull(proposta.dataDecisione());
        assertEquals(List.of(pranzo, cena), piano.turni());
    }

    @Test void senzaAvvisiBastaLaPrimaApprovazione() {
        var originale = richiesta(IN_ATTESA_CAPOSALA);
        var esito = service.preparaApprovazione(originale, 42, DECISIONE, List.of(), false);

        // Il nuovo record contiene la decisione e conserva i dati originali per lo storico.
        assertEquals(new RichiestaScambio(17, 5, 8, PRANZO, CENA, APPROVATO, INVIO,
                "Impegno personale", 42, DECISIONE, null), esito);
        assertFalse(esito.attiva());
        assertEquals(richiesta(IN_ATTESA_CAPOSALA), originale);
    }

    @Test void senzaConfermaDegliAvvisiLaRichiestaRestaInAttesa() {
        var proposta = richiesta(IN_ATTESA_CAPOSALA);
        var avvisi = List.of("Riposo insufficiente");
        assertThrows(IllegalStateException.class,
                () -> service.preparaApprovazione(proposta, 42, DECISIONE, avvisi, false));
        assertEquals(richiesta(IN_ATTESA_CAPOSALA), proposta);
    }

    @Test void confermandoGliAvvisiSiPuoPreparareAncheLaDecisioneDelTitolare() {
        var proposta = richiesta(IN_ATTESA_TITOLARE);
        var avvisi = List.of("Riposo insufficiente", "Monte ore superato");
        var esito = service.preparaApprovazione(proposta, 71, DECISIONE, avvisi, true);
        assertEquals(APPROVATO, esito.stato());
        assertEquals(71, esito.responsabileId());
        assertNull(esito.motivazioneRifiuto());
    }

    @Test void laConfermaNonPermetteDiSaltareIlCollegaONuoveDecisioniSuRichiesteChiuse() {
        var proposta = richiesta(IN_ATTESA_CAPOSALA);
        var approvata = service.preparaApprovazione(proposta, 42, DECISIONE, List.of(), false);
        var rifiutata = service.preparaRifiuto(proposta, 42, "Copertura insufficiente", DECISIONE);
        for (var r : List.of(richiesta(IN_ATTESA_COLLEGA), richiesta(RIFIUTATO_COLLEGA),
                richiesta(SCADUTO), richiesta(ANNULLATO), approvata, rifiutata)) {
            assertThrows(IllegalArgumentException.class, () -> service.preparaApprovazione(
                    r, 71, DECISIONE.plusMinutes(1), List.of("Avviso"), true), r.stato().name());
        }
    }

    @Test void unEsitoMancanteNonEquivaleAUnaVerificaSenzaAvvisi() {
        var proposta = richiesta(IN_ATTESA_CAPOSALA);
        assertThrows(NullPointerException.class,
                () -> service.preparaApprovazione(proposta, 42, DECISIONE, null, true));
    }

    @Test void conservaLoScambioERegistraLaDecisioneSeparatamente() {
        var originale = richiesta(IN_ATTESA_CAPOSALA);
        var esito = service.preparaRifiuto(originale, 42, "  Copertura insufficiente  ", DECISIONE);

        // Il confronto tra record verifica tutti i campi, compresi i due turni e le due motivazioni.
        assertEquals(new RichiestaScambio(17, 5, 8, PRANZO, CENA, RIFIUTATO, INVIO,
                "Impegno personale", 42, DECISIONE, "Copertura insufficiente"), esito);
        assertFalse(esito.attiva());
        assertEquals(richiesta(IN_ATTESA_CAPOSALA), originale);
    }

    @Test void preparaAncheIlRifiutoDiUnaRichiestaInAttesaDelTitolare() {
        var esito = service.preparaRifiuto(richiesta(IN_ATTESA_TITOLARE), 71,
                "Manca un caposala", DECISIONE);
        assertEquals(RIFIUTATO, esito.stato());
        assertEquals(71, esito.responsabileId());
    }

    @Test void richiedeUnMotivoLeggibile() {
        var proposta = richiesta(IN_ATTESA_CAPOSALA);
        for (String motivo : new String[]{null, "", "   "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.preparaRifiuto(proposta, 42, motivo, DECISIONE));
        }
    }

    @Test void escludeLeProposteNonAccettateDalCollegaOChiuse() {
        for (var stato : List.of(IN_ATTESA_COLLEGA, RIFIUTATO_COLLEGA, SCADUTO, ANNULLATO)) {
            var proposta = richiesta(stato);
            assertThrows(IllegalArgumentException.class,
                    () -> service.preparaRifiuto(proposta, 42, "Motivo", DECISIONE), stato.name());
        }
    }

    @Test void impedisceDiSovrascrivereUnaDecisioneDefinitiva() {
        var approvata = new RichiestaScambio(17, 5, 8, PRANZO, CENA, APPROVATO,
                INVIO, "Impegno personale", 42, DECISIONE, null);
        var rifiutata = service.preparaRifiuto(richiesta(IN_ATTESA_CAPOSALA), 42, "Motivo", DECISIONE);
        for (var conclusa : List.of(approvata, rifiutata)) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.preparaRifiuto(conclusa, 71, "Altro motivo", DECISIONE.plusHours(1)));
        }
    }

    @Test void escludeAutoreNonValidoODecisionePrecedenteAllInvio() {
        var proposta = richiesta(IN_ATTESA_CAPOSALA);
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRifiuto(proposta, 0, "Motivo", DECISIONE));
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRifiuto(proposta, 42, "Motivo", INVIO.minusMinutes(1)));
    }
}
