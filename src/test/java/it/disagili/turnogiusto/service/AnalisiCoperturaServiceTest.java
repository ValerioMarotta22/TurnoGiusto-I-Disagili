package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AnalisiCoperturaServiceTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 12, 21);
    private final VerificatoreVincoliUS07 vincoli = new VerificatoreVincoliUS07();
    private final AnalisiCoperturaService service = new AnalisiCoperturaService(vincoli);

    @Test void setteFestiviRichiedonoDueCamerieriEIlMinimoSiTrovaRapidamente() {
        // Caso riproducibile anche senza DB: 5 full-time, part-time da 20/20/24 ore.
        // Le sole ore nominali farebbero sembrare sufficiente un unico full-time aggiuntivo.
        List<Turno> turni = new ArrayList<>();
        for (int giorno = 0; giorno < 7; giorno++) {
            var data = LUNEDI.plusDays(giorno);
            turni.add(new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, data.atTime(11, 30), data.atTime(16, 0), 2, List.of()));
            turni.add(new Turno(Servizio.CENA, Ruolo.CAMERIERE, data.atTime(18, 0), data.plusDays(1).atTime(0, 30), 5, List.of()));
        }
        List<Contratto> contratti = new ArrayList<>();
        for (int id = 1; id <= 5; id++) contratti.add(contratto(id, TipoContratto.FULL_TIME, 40));
        contratti.add(contratto(6, TipoContratto.PART_TIME, 20));
        contratti.add(contratto(7, TipoContratto.PART_TIME, 20));
        contratti.add(contratto(8, TipoContratto.PART_TIME, 24));
        // Soglia volutamente larga: comprende anche la verifica della copertura dopo le assunzioni.
        assertTimeout(Duration.ofSeconds(15), () -> verificaMinimo(turni, contratti, 1, 1));
    }

    @Test void ventiOreRichiedonoUnPartTimeETrentatreUnFullTime() {
        var brevi = giorni(Ruolo.LAVAPIATTI, 5, 4, 1);
        verificaMinimo(brevi, List.of(), 0, 1);
        var lunghi = giorni(Ruolo.CUOCO, 6, 5.5, 1);
        verificaMinimo(lunghi, List.of(), 1, 0);
    }

    @Test void sessantaOreAggiuntiveSiCopronoConUnFullTimeEUnPartTime() {
        // 120 h richieste, 60 h di organico: le altre 60 si distribuiscono realmente su 40 + 20.
        var turni = giorni(Ruolo.CAMERIERE, 6, 10, 2);
        verificaMinimo(turni, List.of(contratto(1, TipoContratto.FULL_TIME, 30),
                contratto(2, TipoContratto.FULL_TIME, 30)), 1, 1);
    }

    @Test void sessantaOreConcentrateSuTreGiorniRichiedonoDueFullTime() {
        // 40 + 20 ore nominali non bastano: ciascuna delle due persone deve lavorare 30 ore.
        verificaMinimo(giorni(Ruolo.CAMERIERE, 3, 10, 2), List.of(), 2, 0);
    }

    @Test void quotaCamerieriPuoImporreFullTimeAnchePerPocheOre() {
        verificaMinimo(giorni(Ruolo.CAMERIERE, 1, 6.5, 1), List.of(), 1, 0);
        verificaMinimo(giorni(Ruolo.CAMERIERE, 1, 6.5, 3), List.of(), 2, 1);
    }

    @Test void riposoSettimanaleImponeDuePersoneAncheSeLeOreBasterebberoAUna() {
        verificaMinimo(giorni(Ruolo.LAVAPIATTI, 7, 4, 1), List.of(), 0, 2);
    }

    @Test void serviziNelloStessoGiornoERiposoUndiciOreImpedisconoAccorpamenti() {
        var pranzo = new Turno(Servizio.PRANZO, Ruolo.CUOCO, LUNEDI.atTime(10, 0), LUNEDI.atTime(15, 30), 1, List.of());
        var cena = new Turno(Servizio.CENA, Ruolo.CUOCO, LUNEDI.atTime(17, 0), LUNEDI.plusDays(1).atStartOfDay(), 1, List.of());
        verificaMinimo(List.of(pranzo, cena), List.of(), 0, 2);
        var domani = new Turno(Servizio.PRANZO, Ruolo.CUOCO, LUNEDI.plusDays(1).atTime(10, 0), LUNEDI.plusDays(1).atTime(15, 30), 1, List.of());
        verificaMinimo(List.of(cena, domani), List.of(), 0, 2);
    }

    @Test void redistribuiscePrimaDiSuggerireAssunzioni() {
        var turni = giorni(Ruolo.CUOCO, 3, 7, 1);
        var contratti = List.of(contratto(1, TipoContratto.FULL_TIME, 14), contratto(2, TipoContratto.PART_TIME, 7));
        // Il primo e' l'unico disponibile negli ultimi due giorni: va liberato dal primo.
        var esito = analizza(turni, List.of(List.of(1, 2), List.of(1), List.of(1)), contratti, List.of());
        assertTrue(esito.assunzioni().isEmpty());
        assertEquals(0, esito.piano().postiScoperti());
        assertEquals(2, esito.piano().turni().getFirst().assegnazioni().getFirst().dipendenteId());
        assertTrue(vincoli.verificaPiano(esito.piano(), List.of(), contratti).isEmpty());
    }

    @Test void consideraAncheIlRiposoDallaSettimanaPrecedente() {
        var turno = new Turno(Servizio.PRANZO, Ruolo.CUOCO, LUNEDI.atTime(10, 0), LUNEDI.atTime(15, 30), 1, List.of());
        var contratti = List.of(contratto(1, TipoContratto.FULL_TIME, 40));
        var prima = new AssegnazioneTurno(1, LUNEDI.minusDays(1).atTime(17, 0), LUNEDI.atStartOfDay());
        var esito = analizza(List.of(turno), List.of(List.of(1)), contratti, List.of(prima));
        assertEquals(List.of(new SuggerimentoAssunzione(Ruolo.CUOCO, 0, 1)), esito.assunzioni());
    }

    @Test void distingueIRuoliENonMettePersoneIpoteticheNellaBozza() {
        List<Turno> turni = new ArrayList<>();
        for (Ruolo ruolo : Ruolo.values()) turni.addAll(giorni(ruolo, 1, 4, 1));
        var esito = analizza(turni, Collections.nCopies(4, List.of()), List.of(), List.of());
        assertEquals(Set.of(Ruolo.values()), new HashSet<>(esito.assunzioni().stream().map(SuggerimentoAssunzione::ruolo).toList()));
        assertEquals(4, esito.piano().postiScoperti());
        assertTrue(esito.piano().assegnazioni().isEmpty());
    }

    @Test void turniImpossibiliNonProduconoUnConsiglioDiAssunzioneFalso() {
        var turno = new Turno(Servizio.PRANZO, Ruolo.CUOCO, LUNEDI.atTime(10, 0), LUNEDI.plusDays(2).atTime(10, 0), 1, List.of());
        var esito = analizza(List.of(turno), List.of(List.of()), List.of(), List.of());
        assertTrue(esito.assunzioni().isEmpty());
        assertEquals(1, esito.problemi().size());
        assertEquals(1, esito.piano().postiScoperti());
    }

    /** Verifica il consiglio e poi genera una copertura reale con esattamente i contratti consigliati. */
    private void verificaMinimo(List<Turno> turni, List<Contratto> esistenti, int ft, int pt) {
        var candidati = Collections.nCopies(turni.size(), esistenti.stream().map(Contratto::getDipendenteId).toList());
        var esito = analizza(turni, candidati, esistenti, List.of());
        assertEquals(List.of(new SuggerimentoAssunzione(turni.getFirst().ruolo(), ft, pt)), esito.assunzioni());
        assertTrue(esito.problemi().isEmpty());
        List<Contratto> assunti = new ArrayList<>(esistenti);
        for (int i = 0; i < ft + pt; i++) assunti.add(contratto(100 + i,
                i < ft ? TipoContratto.FULL_TIME : TipoContratto.PART_TIME, i < ft ? 40 : 20));
        var completa = analizza(turni, Collections.nCopies(turni.size(), assunti.stream().map(Contratto::getDipendenteId).toList()), assunti, List.of());
        assertEquals(0, completa.piano().postiScoperti());
        assertTrue(completa.assunzioni().isEmpty());
        assertTrue(vincoli.verificaPiano(completa.piano(), List.of(), assunti).isEmpty());
    }

    private AnalisiCoperturaService.Esito analizza(List<Turno> turni, List<List<Integer>> candidati,
                                                 List<Contratto> contratti, List<AssegnazioneTurno> confinanti) {
        return service.analizza(new PianoSettimanale(LUNEDI, turni), candidati, contratti, confinanti);
    }

    private List<Turno> giorni(Ruolo ruolo, int giorni, double ore, int posti) {
        List<Turno> turni = new ArrayList<>();
        for (int i = 0; i < giorni; i++) {
            var inizio = LUNEDI.plusDays(i).atTime(16, 0);
            turni.add(new Turno(Servizio.CENA, ruolo, inizio, inizio.plusMinutes((long) (ore * 60)), posti, List.of()));
        }
        return turni;
    }

    private Contratto contratto(int id, TipoContratto tipo, int ore) {
        return new Contratto(id, id, tipo, ore, BigDecimal.TEN, LUNEDI.minusDays(1), null);
    }
}
