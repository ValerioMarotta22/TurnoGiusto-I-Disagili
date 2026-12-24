package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** US12: piano e assegnazioni di prova, senza database o JavaFX. */
class VerificaScambioServiceTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 12, 21);
    private final VerificaScambioService service = new VerificaScambioService();

    private Turno cena(LocalDate giorno, int id) {
        var inizio = giorno.atTime(18, 0);
        var fine = giorno.plusDays(1).atTime(0, 30);
        return new Turno(Servizio.CENA, Ruolo.CAMERIERE, inizio, fine, 1,
                List.of(new AssegnazioneTurno(id, inizio, fine)));
    }

    @Test void trovaLaCenaDomenicaleAncheSeTerminaLunedi() {
        var domenica = cena(LUNEDI.plusDays(6), 5);
        var piano = new PianoSettimanale(LUNEDI, List.of(cena(LUNEDI, 5), domenica));
        assertEquals(domenica, service.trovaTurnoAssegnato(piano, RiferimentoTurno.daTurno(domenica), 5));
    }

    @Test void stessoDipendenteInUnAltroGiornoNonBasta() {
        var piano = new PianoSettimanale(LUNEDI, List.of(cena(LUNEDI, 5)));
        var riferimento = RiferimentoTurno.daTurno(cena(LUNEDI.plusDays(1), 5));
        var errore = assertThrows(IllegalArgumentException.class,
                () -> service.trovaTurnoAssegnato(piano, riferimento, 5));
        assertTrue(errore.getMessage().contains("presente nel piano"));
    }

    @Test void sostituzioneSuccessivaAllaRichiestaRendeObsoletaLAssegnazione() {
        // Il dipendente 5 lavora ancora nella settimana, ma il suo posto originale ora è di 8.
        var riferimento = RiferimentoTurno.daTurno(cena(LUNEDI, 5));
        var piano = new PianoSettimanale(LUNEDI, List.of(cena(LUNEDI, 8), cena(LUNEDI.plusDays(1), 5)));
        var errore = assertThrows(IllegalArgumentException.class,
                () -> service.trovaTurnoAssegnato(piano, riferimento, 5));
        assertTrue(errore.getMessage().contains("assegnato al turno"));
    }

    @Test void postoScopertoNonEquivaleAUnaAssegnazione() {
        var originale = cena(LUNEDI, 5);
        var vuoto = new Turno(Servizio.CENA, Ruolo.CAMERIERE, originale.inizio(), originale.fine(), 1, List.of());
        var piano = new PianoSettimanale(LUNEDI, List.of(vuoto));
        assertThrows(IllegalArgumentException.class,
                () -> service.trovaTurnoAssegnato(piano, RiferimentoTurno.daTurno(originale), 5));
    }

    // Il dipendente 5 propone il pranzo di lunedì in cambio della cena di mercoledì di 8.
    // Il secondo posto a pranzo permette di verificare che un collega resti al suo posto.
    private Turno pranzo(int primo, int secondo) {
        var inizio = LUNEDI.atTime(11, 30);
        var fine = LUNEDI.atTime(16, 0);
        return new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine, 2, List.of(
                new AssegnazioneTurno(primo, inizio, fine),
                new AssegnazioneTurno(secondo, inizio, fine)));
    }

    private RichiestaScambio richiesta(StatoScambio stato) {
        return new RichiestaScambio(1, 5, 8, RiferimentoTurno.daTurno(pranzo(5, 9)),
                RiferimentoTurno.daTurno(cena(LUNEDI.plusDays(2), 8)), stato,
                LUNEDI.minusDays(1).atTime(10, 0), null, null, null, null);
    }

    @Test void scambiaEntrambiConGliOrariRicevutiEConservaIlRestoDelPiano() {
        var altroTurno = cena(LUNEDI.plusDays(1), 12);
        var incarichi = List.of(new AssegnazioneCaposala(LUNEDI, Servizio.PRANZO, 9));
        var originale = new PianoSettimanale(LUNEDI,
                List.of(pranzo(5, 9), altroTurno, cena(LUNEDI.plusDays(2), 8)), incarichi);

        var simulato = service.simulaScambio(originale, richiesta(StatoScambio.IN_ATTESA_CAPOSALA));

        // Confrontando i record completi verifichiamo anche orari, ordine, ruolo e fabbisogno.
        assertEquals(new PianoSettimanale(LUNEDI,
                List.of(pranzo(8, 9), altroTurno, cena(LUNEDI.plusDays(2), 5)), incarichi), simulato);
        assertEquals(List.of(pranzo(5, 9), altroTurno, cena(LUNEDI.plusDays(2), 8)), originale.turni());
    }

    @Test void laSimulazionePerIlTitolareNonTrasferisceLaNominaDiCaposala() {
        var incarico = new AssegnazioneCaposala(LUNEDI, Servizio.PRANZO, 5);
        var piano = new PianoSettimanale(LUNEDI,
                List.of(pranzo(5, 9), cena(LUNEDI.plusDays(2), 8)), List.of(incarico));

        var simulato = service.simulaScambio(piano, richiesta(StatoScambio.IN_ATTESA_TITOLARE));

        assertEquals(pranzo(8, 9), simulato.turni().get(0));
        assertEquals(List.of(incarico), simulato.caposala());
    }

    @Test void escludeLeRichiesteInAttesaDelCollegaOGiaScadute() {
        var piano = new PianoSettimanale(LUNEDI, List.of(pranzo(5, 9), cena(LUNEDI.plusDays(2), 8)));
        for (var stato : List.of(StatoScambio.IN_ATTESA_COLLEGA, StatoScambio.SCADUTO)) {
            var proposta = richiesta(stato);
            assertThrows(IllegalArgumentException.class, () -> service.simulaScambio(piano, proposta));
        }
    }

    @Test void ilDestinatarioEStatoSostituitoDopoLaRichiesta() {
        var piano = new PianoSettimanale(LUNEDI, List.of(pranzo(5, 9), cena(LUNEDI.plusDays(2), 12)));
        var proposta = richiesta(StatoScambio.IN_ATTESA_CAPOSALA);
        assertThrows(IllegalArgumentException.class, () -> service.simulaScambio(piano, proposta));
    }

    @Test void seIlRichiedenteLavoraGiaACenaNonRimaneUnoScambioParziale() {
        // La prima sostituzione è possibile. La seconda assegnerebbe due volte il 5 a cena.
        var sera = cena(LUNEDI.plusDays(2), 8);
        var cenaConEntrambi = new Turno(sera.servizio(), sera.ruolo(), sera.inizio(), sera.fine(), 2,
                List.of(sera.assegnazioni().get(0), new AssegnazioneTurno(5, sera.inizio(), sera.fine())));
        var piano = new PianoSettimanale(LUNEDI, List.of(pranzo(5, 9), cenaConEntrambi));
        var proposta = richiesta(StatoScambio.IN_ATTESA_CAPOSALA);

        var errore = assertThrows(IllegalArgumentException.class, () -> service.simulaScambio(piano, proposta));
        assertTrue(errore.getMessage().contains("già assegnato"));
        assertEquals(List.of(pranzo(5, 9), cenaConEntrambi), piano.turni());
    }

    // Da qui usiamo il verificatore reale US07. Tutti i contratti coprono la settimana.
    private Contratto fullTime(int id) {
        return new Contratto(id, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, LUNEDI.minusWeeks(1));
    }

    private PianoSettimanale pianoBase() {
        return new PianoSettimanale(LUNEDI, List.of(pranzo(5, 9), cena(LUNEDI.plusDays(2), 8)));
    }

    @Test void ilNuovoAddettoAlPranzoHaEsattamenteUndiciOreDiRiposo() {
        // Dopo lo scambio 8 passa dalla cena domenicale al pranzo delle 11:30.
        var domenica = cena(LUNEDI.minusDays(1), 8);
        var avvisi = service.verificaScambio(pianoBase(), richiesta(StatoScambio.IN_ATTESA_CAPOSALA),
                domenica.assegnazioni(), List.of(fullTime(5), fullTime(8), fullTime(9)));
        assertEquals(List.of(), avvisi);
    }

    @Test void ilConfinanteSegnalaRiposoInsufficienteSoloPerChiRiceveIlPranzo() {
        // Fine posticipata all'una solo per questa prova. Il pranzo resta alle 11:30.
        var straordinario = new AssegnazioneTurno(8, LUNEDI.minusDays(1).atTime(18, 0), LUNEDI.atTime(1, 0));
        var avvisi = service.verificaScambio(pianoBase(), richiesta(StatoScambio.IN_ATTESA_CAPOSALA),
                List.of(straordinario), List.of(fullTime(5), fullTime(8), fullTime(9)));
        assertEquals(1, avvisi.size(), avvisi.toString());
        assertTrue(avvisi.get(0).contains("Dipendente 8: Riposo di 10 ore e 30 minuti"));
    }

    @Test void laCenaRicevutaSuperaSiaIlMonteOreDelRichiedenteSiaLaQuotaPartTime() {
        // Prima 5 lavora 4h30 su due posti. Dopo lavora 6h30 da solo su un posto.
        var partTime = new Contratto(5, TipoContratto.PART_TIME, 6, BigDecimal.TEN, LUNEDI.minusWeeks(1));
        var avvisi = service.verificaScambio(pianoBase(), richiesta(StatoScambio.IN_ATTESA_CAPOSALA),
                List.of(), List.of(partTime, fullTime(8), fullTime(9)));
        assertTrue(avvisi.stream().anyMatch(a -> a.startsWith("Dipendente 5:")
                && a.contains("6 ore e 30 minuti") && a.contains("limite applicabile")), avvisi.toString());
        assertTrue(avvisi.stream().anyMatch(a -> a.contains("Quota part-time superata")
                && a.contains(Servizio.CENA.toString()) && a.contains("2026-12-23")), avvisi.toString());
    }

    @Test void ilVerificatoreRiceveUnaSolaVoltaIlPianoFinaleCompleto() {
        // Qui isoliamo il collegamento per controllare anche la presenza del turno estraneo.
        var altro = cena(LUNEDI.plusDays(4), 12);
        var piano = new PianoSettimanale(LUNEDI, List.of(pranzo(5, 9), altro, cena(LUNEDI.plusDays(2), 8)));
        var atteso = new PianoSettimanale(LUNEDI, List.of(pranzo(8, 9), altro, cena(LUNEDI.plusDays(2), 5)));
        var confinanti = cena(LUNEDI.minusDays(1), 8).assegnazioni();
        var contratti = List.of(fullTime(5), fullTime(8), fullTime(9), fullTime(12));
        var chiamate = new java.util.ArrayList<List<AssegnazioneTurno>>();
        var prova = new VerificaScambioService((lunedi, proposta, vicini, storico) -> {
            assertEquals(LUNEDI, lunedi);
            assertEquals(confinanti, vicini);
            assertEquals(contratti, storico);
            chiamate.add(proposta);
            return List.of("Avviso di prova");
        });
        var avvisi = prova.verificaScambio(piano, richiesta(StatoScambio.IN_ATTESA_TITOLARE),
                confinanti, contratti);
        assertEquals(List.of(atteso.assegnazioni()), chiamate);
        assertEquals(List.of("Avviso di prova"), avvisi);
    }
}
