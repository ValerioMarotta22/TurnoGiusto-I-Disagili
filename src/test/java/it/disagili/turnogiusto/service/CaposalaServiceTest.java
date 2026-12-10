package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.Contratto;
import it.disagili.turnogiusto.model.AssegnazioneCaposala;
import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Servizio;
import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.model.TipoAssenza;
import it.disagili.turnogiusto.model.Dipendente;
import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.model.TipoContratto;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Requisiti contrattuali e presenza nel servizio US22, in memoria con date fisse.
 * Non servono MySQL o JavaFX: il selettore grafico è provato a parte.
 */
class CaposalaServiceTest {
    private static final LocalDate INIZIO = LocalDate.of(2026, 12, 1);
    private static final LocalDate FINE = LocalDate.of(2026, 12, 31);
    private final CaposalaService service = new CaposalaService();

    @Test
    void confermaCollettivaConservaTurniENonModificaLaPropostaOriginale() {
        var originale = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5),
                turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5));
        var dati = Map.of(INIZIO, List.of(cameriere()));
        var proposta = service.proponi(originale, dati);
        var confermato = service.confermaTutti(proposta, dati);
        assertEquals(2, confermato.caposala().size());
        assertTrue(confermato.caposala().stream().allMatch(AssegnazioneCaposala::confermato));
        assertTrue(proposta.caposala().stream().noneMatch(AssegnazioneCaposala::confermato));
        assertEquals(originale.turni(), confermato.turni());
        assertEquals(confermato, service.confermaTutti(confermato, dati));
    }

    @Test
    void confermaCollettivaRifiutaServiziMancantiOContrattiCambiatiSenzaConfermeParziali() {
        var originale = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5),
                turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 6));
        var dati = Map.of(INIZIO, List.of(cameriere(), cameriereConId(6)));
        var proposta = service.proponi(originale, dati);
        var cambiato = cameriereConId(6);
        cambiato.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        assertThrows(IllegalArgumentException.class,
                () -> service.confermaTutti(proposta, Map.of(INIZIO, List.of(cameriere(), cambiato))));
        assertTrue(proposta.caposala().stream().noneMatch(AssegnazioneCaposala::confermato));
        var incompleto = new PianoSettimanale(originale.inizioSettimana(), originale.turni(),
                List.of(proposta.caposala().getFirst()));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service.confermaTutti(incompleto, dati)).getMessage().contains("Cena: caposala da assegnare"));
    }

    @Test
    void ferieMalattiaEPermessoEscludonoDaiSostitutiSoloSeSiSovrappongonoAlServizio() {
        var piano = pianoConDueCamerieri();
        var persone = List.of(cameriere(), cameriereConId(6));
        for (TipoAssenza tipo : TipoAssenza.values()) {
            var assenze = List.of(new Assenza(5, INIZIO.atTime(15, 0), INIZIO.atTime(17, 0), tipo, 1));
            assertEquals(List.of(6), service.candidati(piano, INIZIO, Servizio.PRANZO, persone, assenze)
                    .stream().map(Dipendente::getId).toList(), tipo.name());
        }
        // Fine esclusa: un'assenza che comincia quando il pranzo finisce non conta.
        var dopo = List.of(new Assenza(5, INIZIO.atTime(16, 0), INIZIO.atTime(17, 0), TipoAssenza.PERMESSO, 1));
        assertEquals(2, service.candidati(piano, INIZIO, Servizio.PRANZO, persone, dopo).size());
        assertFalse(service.assente(piano, INIZIO, Servizio.PRANZO, 5, dopo));
    }

    @Test
    void caposalaAssenteSegnalaLaMancanzaEProponeIFullTimeDelTurno() {
        var piano = service.assegna(pianoConDueCamerieri(), INIZIO, Servizio.PRANZO, cameriere());
        var persone = List.of(cameriere(), cameriereConId(6));
        var malattia = new Assenza(5, INIZIO.atStartOfDay(), INIZIO.plusDays(1).atStartOfDay(),
                TipoAssenza.MALATTIA, 1);

        assertTrue(service.caposalaMancante(piano, INIZIO, Servizio.PRANZO, persone, List.of()).isEmpty());
        String avviso = service.caposalaMancante(piano, INIZIO, Servizio.PRANZO, persone, List.of(malattia))
                .orElseThrow();
        assertTrue(avviso.startsWith("manca il caposala: Anna Rossi è assente."), avviso);
        assertTrue(avviso.contains("Possono sostituirlo: Anna Rossi."), avviso); // il 6 ha lo stesso nome di prova

        var soloLui = List.of(cameriere());
        assertTrue(service.caposalaMancante(piano, INIZIO, Servizio.PRANZO, soloLui, List.of(malattia))
                .orElseThrow().contains("Nessun cameriere full-time del turno può sostituirlo."));
    }

    @Test
    void unaPersonaAssenteNonPuoEssereSceltaNeConfermata() {
        var piano = pianoConDueCamerieri();
        var ferie = List.of(new Assenza(5, INIZIO.atStartOfDay(), INIZIO.plusDays(1).atStartOfDay(),
                TipoAssenza.FERIE, 1));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service.assegna(piano, INIZIO, Servizio.PRANZO, cameriere(), ferie))
                .getMessage().contains("assente"));
        var persone = List.of(cameriere(), cameriereConId(6));
        var proposta = service.proponi(piano, Map.of(INIZIO, persone));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> service.confermaTutti(proposta, Map.of(INIZIO, persone), ferie))
                .getMessage().contains("caposala assente"));
        assertTrue(service.assegna(piano, INIZIO, Servizio.PRANZO, cameriereConId(6), ferie)
                .caposala().getFirst().confermato());
    }

    private static PianoSettimanale pianoConDueCamerieri() {
        var inizio = INIZIO.atTime(11, 30);
        var fine = INIZIO.atTime(16, 0);
        return new PianoSettimanale(LocalDate.of(2026, 11, 30), List.of(new Turno(Servizio.PRANZO, Ruolo.CAMERIERE,
                inizio, fine, 2, List.of(new AssegnazioneTurno(5, inizio, fine), new AssegnazioneTurno(6, inizio, fine)))));
    }

    @Test
    void laPropostaRichiedeConfermaEAssegnaLaConfermaSenzaDuplicarla() {
        var piano = piano(turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5));
        var proposto = service.proponi(piano, Map.of(INIZIO, List.of(cameriere())));
        assertTrue(service.avviso(proposto, INIZIO, Servizio.CENA, List.of(cameriere()))
                .orElseThrow().contains("in attesa di conferma"));
        var confermato = service.assegna(proposto, INIZIO, Servizio.CENA, cameriere());
        assertEquals(1, confermato.caposala().size());
        assertTrue(confermato.caposala().getFirst().confermato());
        assertTrue(service.avviso(confermato, INIZIO, Servizio.CENA, List.of(cameriere())).isEmpty());
        assertFalse(proposto.caposala().getFirst().confermato());
    }

    @Test
    void unaPropostaNonValidaMostraIlProblemaPrimaDellaRichiestaDiConferma() {
        var proposta = new AssegnazioneCaposala(INIZIO, Servizio.CENA, 5, false);
        var rimosso = new PianoSettimanale(INIZIO.minusDays(1),
                List.of(turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 6)), List.of(proposta));
        assertTrue(service.avviso(rimosso, INIZIO, Servizio.CENA, List.of(cameriere()))
                .orElseThrow().contains("da riassegnare"));
        var presente = new PianoSettimanale(INIZIO.minusDays(1),
                List.of(turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5)), List.of(proposta));
        var partTime = cameriere();
        partTime.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        assertTrue(service.avviso(presente, INIZIO, Servizio.CENA, List.of(partTime))
                .orElseThrow().contains("non è più idoneo"));
        assertEquals(List.of(proposta), presente.caposala());
    }

    @Test
    void proponeUnSoloCaposalaConIdMinimoAncheConPiuRuoli() {
        var inizio = INIZIO.atTime(11, 30);
        var fine = INIZIO.atTime(16, 0);
        var camerieri = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine, 2,
                List.of(new AssegnazioneTurno(8, inizio, fine), new AssegnazioneTurno(5, inizio, fine)));
        var originale = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CUOCO, 9), camerieri);
        // Ordine invertito e ID 1 non assegnato: vince 5, non il primo nell'elenco.
        var dati = Map.of(INIZIO, List.of(cameriereConId(8), cameriereConId(1), cameriere()));
        var risultato = service.proponi(originale, dati);
        assertEquals(List.of(new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5, false)), risultato.caposala());
        assertEquals(originale.turni(), risultato.turni());
        assertEquals(originale.assegnazioni(), risultato.assegnazioni());
        assertEquals(originale.postiScoperti(), risultato.postiScoperti());
        assertTrue(originale.caposala().isEmpty());
        assertEquals(risultato, service.proponi(risultato, dati));
    }

    @Test
    void usaIlContrattoDelGiornoPerOgniServizio() {
        var domani = INIZIO.plusDays(1);
        var oggiFullTime = cameriere();
        var domaniPartTime = cameriere();
        domaniPartTime.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        var originale = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5),
                turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5),
                turno(domani, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        var risultato = service.proponi(originale, Map.of(
                INIZIO, List.of(oggiFullTime), domani, List.of(domaniPartTime)));
        assertEquals(List.of(new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5, false),
                new AssegnazioneCaposala(INIZIO, Servizio.CENA, 5, false)), risultato.caposala());
    }

    @Test
    void senzaCandidatiLasciaIlServizioSenzaIncarico() {
        var originale = piano(turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5));
        var scaduto = cameriere();
        scaduto.getContratto().setDataInizio(INIZIO.minusMonths(1));
        scaduto.getContratto().setDataFine(INIZIO.minusDays(1));
        var risultato = service.proponi(originale, Map.of(INIZIO, List.of(scaduto)));
        assertTrue(risultato.caposala().isEmpty());
        assertEquals(originale, risultato);
        assertTrue(service.avviso(risultato, INIZIO, Servizio.CENA, List.of(scaduto)).isPresent());
        assertTrue(service.proponi(originale, Map.of(INIZIO, List.of())).caposala().isEmpty());
    }

    @Test
    void nonSovrascriveIncarichiEsistentiAncheSeNonPiuValidi() {
        for (boolean confermato : new boolean[]{true, false}) {
            var incarico = new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 8, confermato);
            var originale = new PianoSettimanale(INIZIO.minusDays(1),
                    List.of(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5)), List.of(incarico));
            var risultato = service.proponi(originale, Map.of(INIZIO, List.of(cameriere())));
            // La persona 8 e stata rimossa: occorre una decisione, non una sostituzione silenziosa.
            assertEquals(List.of(incarico), risultato.caposala());
            assertTrue(service.avviso(risultato, INIZIO, Servizio.PRANZO, List.of(cameriere()))
                    .orElseThrow().contains("da riassegnare"));
        }
    }

    @Test
    void rifiutaDatiMancantiSenzaModificareIlPiano() {
        var originale = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5),
                turno(INIZIO.plusDays(1), Servizio.CENA, Ruolo.CAMERIERE, 5));
        assertThrows(IllegalArgumentException.class,
                () -> service.proponi(originale, Map.of(INIZIO, List.of(cameriere()))));
        assertTrue(originale.caposala().isEmpty());
        assertThrows(NullPointerException.class, () -> service.proponi(null, Map.of()));
        assertThrows(NullPointerException.class, () -> service.proponi(originale, null));
        assertTrue(service.proponi(piano(), Map.of()).caposala().isEmpty());
    }

    @Test
    void accettaUnCameriereFullTimeNelPeriodoContrattuale() {
        assertTrue(service.haRequisitiContrattuali(cameriere(), INIZIO.plusDays(10)));
    }

    @Test
    void includeIlPrimoELultimoGiornoDelContratto() {
        // Gli estremi del contratto sono inclusivi anche per l'incarico.
        assertTrue(service.haRequisitiContrattuali(cameriere(), INIZIO));
        assertTrue(service.haRequisitiContrattuali(cameriere(), FINE));
    }

    @Test
    void rifiutaUnContrattoFuturoOScadutoRispettoAlServizio() {
        assertFalse(service.haRequisitiContrattuali(cameriere(), INIZIO.minusDays(1)));
        assertFalse(service.haRequisitiContrattuali(cameriere(), FINE.plusDays(1)));
    }

    @Test
    void accettaUnContrattoSenzaScadenzaAnchePerUnServizioFuturo() {
        var dipendente = cameriere();
        dipendente.getContratto().setDataFine(null);
        assertTrue(service.haRequisitiContrattuali(dipendente, INIZIO.plusYears(1)));
    }

    @Test
    void escludeICamerieriPartTime() {
        var dipendente = cameriere();
        dipendente.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        dipendente.getContratto().setOreSettimanali(20);
        assertFalse(service.haRequisitiContrattuali(dipendente, INIZIO));
    }

    @Test
    void escludeTuttiGliAltriRuoliAncheSeFullTime() {
        for (Ruolo ruolo : Ruolo.values()) {
            if (ruolo == Ruolo.CAMERIERE) continue;
            var dipendente = cameriere();
            dipendente.setRuolo(ruolo);
            assertFalse(service.haRequisitiContrattuali(dipendente, INIZIO), ruolo.name());
        }
    }

    @Test
    void escludeDipendentiMancantiONonRegistrati() {
        assertFalse(service.haRequisitiContrattuali(null, INIZIO));
        for (int id : new int[]{0, -1}) {
            var dipendente = cameriere();
            dipendente.setId(id);
            assertFalse(service.haRequisitiContrattuali(dipendente, INIZIO));
        }
    }

    @Test
    void escludeUnDipendenteSenzaContratto() {
        var dipendente = cameriere();
        dipendente.setContratto(null);
        assertFalse(service.haRequisitiContrattuali(dipendente, INIZIO));
    }

    @Test
    void richiedeLaDataDelServizio() {
        // Non deve sostituire silenziosamente la data mancante con quella di oggi.
        assertThrows(NullPointerException.class,
                () -> service.haRequisitiContrattuali(cameriere(), null));
    }

    @Test
    void accettaIlCameriereGiaAssegnatoSenzaCambiareIlPiano() {
        var turno = turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5);
        var piano = piano(turno);
        assertTrue(service.haRequisitiNelServizio(piano, INIZIO, Servizio.PRANZO, cameriere()));
        assertEquals(List.of(turno), piano.turni());
        assertEquals(1, piano.assegnazioni().size());
        assertTrue(piano.caposala().isEmpty());
    }

    @Test
    void escludeChiLavoraSoloInUnAltroGiornoOServizio() {
        var piano = piano(turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5),
                turno(INIZIO.plusDays(1), Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        assertFalse(service.haRequisitiNelServizio(piano, INIZIO, Servizio.PRANZO, cameriere()));
    }

    @Test
    void escludeChiNonEAssegnatoAncheSeHaUnContrattoIdoneo() {
        var piano = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 6));
        assertFalse(service.haRequisitiNelServizio(piano, INIZIO, Servizio.PRANZO, cameriere()));
        assertFalse(service.haRequisitiNelServizio(piano(), INIZIO, Servizio.PRANZO, cameriere()));
    }

    @Test
    void escludeUnaPresenzaNellaRigaDiUnAltroRuolo() {
        // Anche con anagrafica da cameriere, l'assegnazione deve essere nella riga corretta.
        var piano = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CUOCO, 5));
        assertFalse(service.haRequisitiNelServizio(piano, INIZIO, Servizio.PRANZO, cameriere()));
    }

    @Test
    void laPresenzaNonBastaSeMancanoIRequisitiContrattuali() {
        var piano = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        var partTime = cameriere();
        partTime.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        var scaduto = cameriere();
        scaduto.getContratto().setDataInizio(INIZIO.minusMonths(1));
        scaduto.getContratto().setDataFine(INIZIO.minusDays(1));
        var senzaContratto = cameriere();
        senzaContratto.setContratto(null);
        for (Dipendente dipendente : List.of(partTime, scaduto, senzaContratto)) {
            assertFalse(service.haRequisitiNelServizio(piano, INIZIO, Servizio.PRANZO, dipendente));
        }
        assertFalse(service.haRequisitiNelServizio(piano, INIZIO, Servizio.PRANZO, null));
    }

    @Test
    void laCenaDomenicaleRestaNelServizioDellaDomenica() {
        var domenica = LocalDate.of(2026, 12, 6);
        var piano = piano(turno(domenica, Servizio.CENA, Ruolo.CAMERIERE, 5));
        assertTrue(service.haRequisitiNelServizio(piano, domenica, Servizio.CENA, cameriere()));
        assertFalse(service.haRequisitiNelServizio(piano, domenica.plusDays(1), Servizio.CENA, cameriere()));
    }

    @Test
    void richiedePianoGiornoEServizioPerControllareLaPresenza() {
        assertThrows(NullPointerException.class,
                () -> service.haRequisitiNelServizio(null, INIZIO, Servizio.PRANZO, cameriere()));
        assertThrows(NullPointerException.class,
                () -> service.haRequisitiNelServizio(piano(), null, Servizio.PRANZO, cameriere()));
        assertThrows(NullPointerException.class,
                () -> service.haRequisitiNelServizio(piano(), INIZIO, null, cameriere()));
    }

    @Test
    void elencoCandidatiIncludeSoloCamerieriFullTimeDelServizioScelto() {
        var anna = cameriere();
        var luca = cameriereConId(6);
        luca.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        luca.getContratto().setOreSettimanali(20);
        var marco = cameriereConId(7);
        var scaduto = cameriereConId(8);
        scaduto.getContratto().setDataInizio(INIZIO.minusMonths(1));
        scaduto.getContratto().setDataFine(INIZIO.minusDays(1));

        var inizio = INIZIO.atTime(11, 30);
        var fine = INIZIO.atTime(16, 0);
        var pranzo = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine, 3,
                List.of(new AssegnazioneTurno(5, inizio, fine),
                        new AssegnazioneTurno(6, inizio, fine),
                        new AssegnazioneTurno(8, inizio, fine)));
        var piano = piano(pranzo, turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 7));

        // Luca e scaduto sono presenti ma non idonei; Marco lavora solo a cena.
        assertEquals(List.of(anna), service.candidati(piano, INIZIO, Servizio.PRANZO,
                List.of(anna, luca, marco, scaduto)));
    }

    @Test
    void elencoCandidatiMantieneTutteLeAlternativeSenzaDuplicareLoStessoId() {
        var anna = cameriere();
        var altraAnna = cameriere(); // Oggetto diverso, stessa persona registrata.
        var altroCameriere = cameriereConId(6);
        var inizio = INIZIO.atTime(11, 30);
        var fine = INIZIO.atTime(16, 0);
        var turno = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine, 2,
                List.of(new AssegnazioneTurno(5, inizio, fine),
                        new AssegnazioneTurno(6, inizio, fine)));
        var piano = piano(turno);

        var candidati = service.candidati(piano, INIZIO, Servizio.PRANZO,
                List.of(anna, altraAnna, altroCameriere));

        assertEquals(List.of(5, 6), candidati.stream().map(Dipendente::getId).toList());
        // Elencare le opzioni non conferma automaticamente alcun incarico.
        assertTrue(piano.caposala().isEmpty());
        assertEquals(2, piano.assegnazioni().size());
    }

    @Test
    void elencoCandidatiEvuotoSeNonCiSonoPersoneAmmesse() {
        var piano = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        assertTrue(service.candidati(piano, INIZIO, Servizio.PRANZO, List.of()).isEmpty());
        assertTrue(service.candidati(piano(), INIZIO, Servizio.PRANZO,
                List.of(cameriere())).isEmpty());
        assertTrue(service.candidati(piano, INIZIO, Servizio.CENA,
                List.of(cameriere())).isEmpty());
    }

    @Test
    void elencoCandidatiRichiedeIlContestoAncheQuandoLElencoEvUoto() {
        // Con una lista vuota il filtro non viene eseguito: i parametri vanno
        // comunque verificati prima di iniziare a scorrere i dipendenti.
        assertThrows(NullPointerException.class,
                () -> service.candidati(null, INIZIO, Servizio.PRANZO, List.of()));
        assertThrows(NullPointerException.class,
                () -> service.candidati(piano(), null, Servizio.PRANZO, List.of()));
        assertThrows(NullPointerException.class,
                () -> service.candidati(piano(), INIZIO, null, List.of()));
        assertThrows(NullPointerException.class,
                () -> service.candidati(piano(), INIZIO, Servizio.PRANZO, null));
    }

    @Test
    void assegnaNellaNuovaBozzaSenzaCambiareTurniOOriginale() {
        var originale = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));

        var risultato = service.assegna(originale, INIZIO, Servizio.PRANZO, cameriere());

        assertEquals(List.of(new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5)),
                risultato.caposala());
        assertTrue(originale.caposala().isEmpty());
        assertNotSame(originale, risultato);
        assertEquals(originale.turni(), risultato.turni());
        assertEquals(originale.assegnazioni(), risultato.assegnazioni());
        assertEquals(originale.postiScoperti(), risultato.postiScoperti());
    }

    @Test
    void sostituisceSoloLIncaricoSceltoConservandoGliAltriServizi() {
        var inizio = INIZIO.atTime(11, 30);
        var fine = INIZIO.atTime(16, 0);
        var pranzo = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine, 2,
                List.of(new AssegnazioneTurno(5, inizio, fine),
                        new AssegnazioneTurno(6, inizio, fine)));
        var precedente = new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5);
        var cena = new AssegnazioneCaposala(INIZIO, Servizio.CENA, 7);
        var domani = new AssegnazioneCaposala(INIZIO.plusDays(1), Servizio.PRANZO, 8);
        var originale = new PianoSettimanale(LocalDate.of(2026, 11, 30),
                List.of(pranzo, turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 7),
                        turno(INIZIO.plusDays(1), Servizio.PRANZO, Ruolo.CAMERIERE, 8)),
                List.of(precedente, cena, domani));

        var risultato = service.assegna(originale, INIZIO, Servizio.PRANZO, cameriereConId(6));

        // Cambia solo il responsabile del pranzo: Anna resta assegnata al lavoro.
        assertEquals(3, risultato.caposala().size());
        assertTrue(risultato.caposala().containsAll(List.of(cena, domani,
                new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 6))));
        assertFalse(risultato.caposala().contains(precedente));
        assertEquals(List.of(precedente, cena, domani), originale.caposala());
        assertEquals(originale.turni(), risultato.turni());
    }

    @Test
    void confermareDueVolteLaStessaPersonaNonDuplicaLIncarico() {
        var piano = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        var prima = service.assegna(piano, INIZIO, Servizio.PRANZO, cameriere());
        var seconda = service.assegna(prima, INIZIO, Servizio.PRANZO, cameriere());

        assertEquals(prima, seconda);
        assertEquals(1, seconda.caposala().size());
    }

    @Test
    void rifiutaUnCandidatoRimossoDopoLaLetturaDelSelettore() {
        var anna = cameriere();
        var precedente = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        assertEquals(List.of(anna), service.candidati(precedente, INIZIO, Servizio.PRANZO, List.of(anna)));
        // Nel frattempo il piano risultante non contiene piu Anna al pranzo.
        var aggiornato = piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 6));

        var errore = assertThrows(IllegalArgumentException.class,
                () -> service.assegna(aggiornato, INIZIO, Servizio.PRANZO, anna));

        assertTrue(errore.getMessage().contains("Scegli un cameriere full-time"));
        assertTrue(aggiornato.caposala().isEmpty());
        assertEquals(6, aggiornato.assegnazioni().getFirst().dipendenteId());
    }

    @Test
    void rifiutaRequisitiContrattualiNonValidiSenzaPerdereLIncaricoPrecedente() {
        var piano = service.assegna(piano(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5)),
                INIZIO, Servizio.PRANZO, cameriere());
        var partTime = cameriere();
        partTime.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        var futuro = cameriere();
        futuro.getContratto().setDataInizio(INIZIO.plusDays(1));

        for (Dipendente candidato : List.of(partTime, futuro)) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.assegna(piano, INIZIO, Servizio.PRANZO, candidato));
        }
        assertThrows(IllegalArgumentException.class,
                () -> service.assegna(piano, INIZIO, Servizio.PRANZO, null));
        assertEquals(List.of(new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5)), piano.caposala());
    }

    @Test
    void avvisaSeMancaLIncaricoDelServizioAncheQuandoAltriSonoAssegnati() {
        var righe = List.of(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5),
                turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5),
                turno(INIZIO.plusDays(1), Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        var piano = new PianoSettimanale(INIZIO.minusDays(1), righe, List.of(
                new AssegnazioneCaposala(INIZIO, Servizio.CENA, 5),
                new AssegnazioneCaposala(INIZIO.plusDays(1), Servizio.PRANZO, 5)));

        assertEquals("Caposala da assegnare.",
                service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(cameriere())).orElseThrow());
        assertEquals(2, piano.caposala().size());
    }

    @Test
    void nessunAvvisoSeIlCaposalaRispettaIControlliDisponibili() {
        var piano = pianoConCaposala(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        assertTrue(service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(cameriere())).isEmpty());
        assertEquals(1, piano.caposala().size());
    }

    @Test
    void avvisaDellaRimozioneAncheSeLaPersonaLavoraInUnAltroServizio() {
        var piano = pianoConCaposala(
                turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 6),
                turno(INIZIO, Servizio.CENA, Ruolo.CAMERIERE, 5));
        var incarichiPrima = piano.caposala();
        var turniPrima = piano.turni();

        var avviso = service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(cameriere()));

        assertTrue(avviso.orElseThrow().contains("Caposala da riassegnare"));
        assertEquals(incarichiPrima, piano.caposala());
        assertEquals(turniPrima, piano.turni());
    }

    @Test
    void distingueDatiMancantiDaUnCaposalaVerificato() {
        var piano = pianoConCaposala(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        // Avere altri dipendenti caricati non permette di verificare quello incaricato.
        var avviso = service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(cameriereConId(6)));
        assertTrue(avviso.orElseThrow().contains("dati del dipendente non disponibili"));
        assertEquals(5, piano.caposala().getFirst().dipendenteId());
    }

    @Test
    void mantieneLAvvisoELIncaricoQuandoIlContrattoNonEValido() {
        var piano = pianoConCaposala(turno(INIZIO, Servizio.PRANZO, Ruolo.CAMERIERE, 5));
        var partTime = cameriere();
        partTime.getContratto().setTipoContratto(TipoContratto.PART_TIME);
        var scaduto = cameriere();
        scaduto.getContratto().setDataInizio(INIZIO.minusMonths(1));
        scaduto.getContratto().setDataFine(INIZIO.minusDays(1));
        var senzaContratto = cameriere();
        senzaContratto.setContratto(null);
        for (Dipendente dipendente : List.of(partTime, scaduto, senzaContratto)) {
            var avviso = service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(dipendente));
            assertTrue(avviso.orElseThrow().contains("non è più idoneo"));
            // Una seconda verifica deve continuare a segnalare il problema.
            assertEquals(avviso, service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(dipendente)));
        }
        assertEquals(List.of(new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5)), piano.caposala());
    }

    @Test
    void segnalaNonIdoneitaSeLaPersonaPresenteHaUnAltroRuolo() {
        var piano = pianoConCaposala(turno(INIZIO, Servizio.PRANZO, Ruolo.CUOCO, 5));
        var dipendente = cameriere();
        dipendente.setRuolo(Ruolo.CUOCO);
        var avviso = service.avviso(piano, INIZIO, Servizio.PRANZO, List.of(dipendente));
        assertTrue(avviso.orElseThrow().contains("non è più idoneo"));
    }

    @Test
    void avvisoRichiedeTuttiIParametriDelControllo() {
        assertThrows(NullPointerException.class,
                () -> service.avviso(null, INIZIO, Servizio.PRANZO, List.of()));
        assertThrows(NullPointerException.class,
                () -> service.avviso(piano(), null, Servizio.PRANZO, List.of()));
        assertThrows(NullPointerException.class,
                () -> service.avviso(piano(), INIZIO, null, List.of()));
        assertThrows(NullPointerException.class,
                () -> service.avviso(piano(), INIZIO, Servizio.PRANZO, null));
    }

    /** Simula anche un incarico salvato diventato non valido dopo una modifica. */
    private static PianoSettimanale pianoConCaposala(Turno... turni) {
        return new PianoSettimanale(INIZIO.minusDays(1), List.of(turni),
                List.of(new AssegnazioneCaposala(INIZIO, Servizio.PRANZO, 5)));
    }

    private static Dipendente cameriereConId(int id) {
        var dipendente = cameriere();
        dipendente.setId(id);
        dipendente.getContratto().setDipendenteId(id);
        return dipendente;
    }

    private static PianoSettimanale piano(Turno... turni) {
        return new PianoSettimanale(LocalDate.of(2026, 11, 30), List.of(turni));
    }

    private static Turno turno(LocalDate giorno, Servizio servizio, Ruolo ruolo, int id) {
        var inizio = servizio == Servizio.PRANZO ? giorno.atTime(11, 30) : giorno.atTime(18, 0);
        var fine = servizio == Servizio.PRANZO ? giorno.atTime(16, 0) : giorno.plusDays(1).atTime(0, 30);
        return new Turno(servizio, ruolo, inizio, fine, 1,
                List.of(new AssegnazioneTurno(id, inizio, fine)));
    }

    private static Dipendente cameriere() {
        var contratto = new Contratto(12, 5, TipoContratto.FULL_TIME, 40,
                new BigDecimal("10.50"), INIZIO, FINE);
        return new Dipendente(5, "Anna", "Rossi", Ruolo.CAMERIERE, contratto);
    }
}
