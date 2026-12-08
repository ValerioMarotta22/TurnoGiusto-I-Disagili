package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.model.Contratto;
import it.disagili.turnogiusto.model.Dipendente;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.model.Servizio;
import it.disagili.turnogiusto.model.TipoAssenza;
import it.disagili.turnogiusto.model.TipoContratto;
import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.repository.DipendenteRepository;
import it.disagili.turnogiusto.repository.PianoRepository;
import it.disagili.turnogiusto.support.AssenzeInMemoria;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** US-20: conteggio di serali e weekend per dipendente e segnalazione degli squilibri. Non serve il database. */
class ConfrontoEquitaServiceTest {

    private static final LocalDate ULTIMO = LocalDate.of(2026, 11, 30); // un lunedi'
    private static final int ANNA = 1, SARA = 2, MARCO = 3, LUCA = 4;
    // giorni della settimana, contati dal lunedi'
    private static final int LUN = 0, MAR = 1, MER = 2, GIO = 3, VEN = 4, SAB = 5, DOM = 6;

    private final Map<LocalDate, List<Turno>> salvati = new HashMap<>();
    private final List<Assenza> assenze = new ArrayList<>();
    private final List<Dipendente> anagrafica = new ArrayList<>(List.of(
            dipendente(ANNA, "Anna", Ruolo.CAMERIERE),
            dipendente(SARA, "Sara", Ruolo.CAMERIERE),
            dipendente(MARCO, "Marco", Ruolo.CAMERIERE),
            dipendente(LUCA, "Luca", Ruolo.CUOCO)));

    private static Dipendente dipendente(int id, String nome, Ruolo ruolo) {
        return dipendente(id, nome, ruolo, TipoContratto.FULL_TIME);
    }

    private static Dipendente dipendente(int id, String nome, Ruolo ruolo, TipoContratto tipo) {
        Contratto contratto = new Contratto(id, tipo, 20, BigDecimal.TEN, LocalDate.of(2026, 1, 1));
        return new Dipendente(id, nome, "Rossi", ruolo, contratto);
    }

    private void turno(LocalDate lunedi, int giorno, Servizio servizio, int... assegnati) {
        LocalDateTime inizio = lunedi.plusDays(giorno).atTime(servizio == Servizio.CENA ? 19 : 11, 0);
        LocalDateTime fine = inizio.plusHours(5);
        List<AssegnazioneTurno> assegnazioni = Arrays.stream(assegnati)
                .mapToObj(id -> new AssegnazioneTurno(id, inizio, fine)).toList();
        salvati.computeIfAbsent(lunedi, l -> new ArrayList<>())
                .add(new Turno(servizio, Ruolo.CAMERIERE, inizio, fine, 3, assegnazioni));
    }

    private ConfrontoEquitaService service() {
        return new ConfrontoEquitaService(new PianoRepository() {
            @Override
            public Optional<PianoSettimanale> trova(LocalDate lunedi) {
                return Optional.ofNullable(salvati.get(lunedi)).map(turni -> new PianoSettimanale(lunedi, turni));
            }
        }, new DipendenteRepository() {
            @Override
            public List<Dipendente> trovaTutti(LocalDate data) {
                return anagrafica;
            }
        }, AssenzeInMemoria.service(assenze.toArray(Assenza[]::new)));
    }

    // Ferie a giornate intere nella settimana ULTIMO, dal giorno al giorno compresi.
    private void ferie(int dipendenteId, int dal, int al) {
        assenze.add(new Assenza(dipendenteId, ULTIMO.plusDays(dal).atStartOfDay(),
                ULTIMO.plusDays(al + 1).atStartOfDay(), TipoAssenza.FERIE, assenze.size() + 1));
    }

    private static ConfrontoEquitaService.Riga riga(ConfrontoEquitaService.Confronto confronto, int dipendenteId) {
        return confronto.righe().stream().filter(r -> r.dipendenteId() == dipendenteId).findFirst().orElseThrow();
    }

    // Criterio 1: per ogni dipendente, quanti turni serali e quanti nel weekend.
    @Test
    void contaSeraliEWeekendPerOgniDipendente() throws SQLException {
        turno(ULTIMO, LUN, Servizio.PRANZO, ANNA);
        turno(ULTIMO, MAR, Servizio.CENA, ANNA, SARA);
        turno(ULTIMO, SAB, Servizio.CENA, ANNA);      // serale E weekend
        turno(ULTIMO, DOM, Servizio.PRANZO, ANNA);    // solo weekend

        ConfrontoEquitaService.Riga anna = riga(service().confronta(ULTIMO, 4), ANNA);

        assertEquals(2, anna.serali().turni());
        assertEquals(2, anna.weekend().turni());
        assertEquals(4, anna.totale());
    }

    @Test
    void laCenaDelVenerdiNonEWeekend() throws SQLException {
        turno(ULTIMO, VEN, Servizio.CENA, ANNA); // finisce alle 00:00 del sabato

        ConfrontoEquitaService.Riga anna = riga(service().confronta(ULTIMO, 1), ANNA);

        assertEquals(1, anna.serali().turni());
        assertEquals(0, anna.weekend().turni());
    }

    @Test
    void chiNonHaTurniCompareConZeroEIRuoliRestanoRaggruppati() throws SQLException {
        turno(ULTIMO, LUN, Servizio.CENA, ANNA);

        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 4);

        assertEquals(4, confronto.righe().size());
        assertEquals(0, riga(confronto, MARCO).totale());
        assertEquals(List.of(Ruolo.CUOCO, Ruolo.CAMERIERE, Ruolo.CAMERIERE, Ruolo.CAMERIERE).stream().sorted().toList(),
                confronto.righe().stream().map(ConfrontoEquitaService.Riga::ruolo).toList());
    }

    // Criterio 2: chi ha molti piu' serali degli altri del suo ruolo viene segnalato.
    @Test
    void segnalaChiSuperaLaMediaDelRuoloDiOltreIlCinquantaPerCentoEDiDueTurni() throws SQLException {
        for (int giorno : new int[]{LUN, MAR, MER, GIO, VEN, SAB}) turno(ULTIMO, giorno, Servizio.CENA, ANNA);
        turno(ULTIMO, LUN, Servizio.CENA, SARA);
        turno(ULTIMO, MAR, Servizio.CENA, MARCO);

        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 1);

        ConfrontoEquitaService.Riga anna = riga(confronto, ANNA);
        assertEquals(8.0 / 3, anna.serali().mediaRuolo(), 0.001); // 6 + 1 + 1 tra i tre camerieri
        assertTrue(anna.serali().squilibrio());
        assertFalse(anna.weekend().squilibrio()); // un solo turno di weekend: sotto lo scarto minimo
        assertFalse(riga(confronto, SARA).haSquilibri());
        assertFalse(riga(confronto, MARCO).haSquilibri());
    }

    @Test
    void segnalaAncheLoSquilibrioDeiWeekend() throws SQLException {
        LocalDate precedente = ULTIMO.minusWeeks(1);
        for (LocalDate lunedi : List.of(precedente, ULTIMO)) {
            turno(lunedi, SAB, Servizio.PRANZO, ANNA);
            turno(lunedi, DOM, Servizio.PRANZO, ANNA);
        }

        ConfrontoEquitaService.Riga anna = riga(service().confronta(ULTIMO, 4), ANNA);

        assertTrue(anna.weekend().squilibrio());
        assertFalse(anna.serali().squilibrio());
    }

    @Test
    void esattamenteIlCinquantaPerCentoInPiuNonBasta() throws SQLException {
        anagrafica.removeIf(d -> d.getId() == MARCO);
        // Anna 6 cene, Sara 2: media 4, e 6 e' esattamente il 150% della media
        for (int giorno : new int[]{LUN, MAR, MER, GIO, VEN, SAB}) turno(ULTIMO, giorno, Servizio.CENA, ANNA);
        turno(ULTIMO, LUN, Servizio.CENA, SARA);
        turno(ULTIMO, MAR, Servizio.CENA, SARA);

        assertFalse(riga(service().confronta(ULTIMO, 1), ANNA).serali().squilibrio());
    }

    @Test
    void oltreIlCinquantaPerCentoMaSottoIDueTurniNonBasta() throws SQLException {
        turno(ULTIMO, LUN, Servizio.CENA, ANNA);
        turno(ULTIMO, MAR, Servizio.CENA, ANNA); // media 2/3: e' il 300%, ma lo scarto e' di 1,33 turni

        assertFalse(riga(service().confronta(ULTIMO, 1), ANNA).serali().squilibrio());
    }

    @Test
    void ilCuocoNonSiConfrontaConICamerieri() throws SQLException {
        for (int giorno : new int[]{LUN, MAR, MER, GIO, VEN}) turno(ULTIMO, giorno, Servizio.CENA, LUCA);

        ConfrontoEquitaService.Riga luca = riga(service().confronta(ULTIMO, 1), LUCA);

        assertEquals(5.0, luca.serali().mediaRuolo(), 0.001); // e' l'unico cuoco: la media e' la sua
        assertFalse(luca.serali().squilibrio());
    }

    @Test
    void sommaLeQuattroSettimaneESaltaQuelleSenzaPiano() throws SQLException {
        turno(ULTIMO.minusWeeks(3), LUN, Servizio.CENA, ANNA);
        turno(ULTIMO, LUN, Servizio.CENA, ANNA);
        turno(ULTIMO.minusWeeks(4), LUN, Servizio.CENA, ANNA); // quinta settimana: fuori dal periodo

        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 4);

        assertEquals(2, riga(confronto, ANNA).serali().turni());
        assertEquals(ULTIMO.minusWeeks(3), confronto.primoGiorno());
        assertEquals(ULTIMO.plusDays(6), confronto.ultimoGiorno());
        assertEquals(List.of(ULTIMO.minusWeeks(2), ULTIMO.minusWeeks(1)), confronto.senzaPiano());
        assertEquals(2, confronto.settimaneConPiano());
    }

    @Test
    void senzaNessunPianoNonCiSonoRighe() throws SQLException {
        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 4);

        assertTrue(confronto.righe().isEmpty());
        assertEquals(0, confronto.settimaneConPiano());
    }

    @Test
    void ilPartTimeCompareConISuoiTurniMaNonVieneSegnalato() throws SQLException {
        anagrafica.add(dipendente(8, "Pia", Ruolo.CAMERIERE, TipoContratto.PART_TIME));
        for (int giorno : new int[]{LUN, MAR, MER, GIO, VEN, SAB}) turno(ULTIMO, giorno, Servizio.CENA, 8);

        ConfrontoEquitaService.Riga pia = riga(service().confronta(ULTIMO, 1), 8);

        assertTrue(pia.partTime());
        assertEquals(6, pia.serali().turni());
        assertFalse(pia.haSquilibri());
    }

    @Test
    void ilPartTimeNonEntraNellaMediaDelRuolo() throws SQLException {
        anagrafica.add(dipendente(8, "Pia", Ruolo.CAMERIERE, TipoContratto.PART_TIME));
        for (int giorno : new int[]{LUN, MAR, MER, GIO, VEN, SAB}) turno(ULTIMO, giorno, Servizio.CENA, ANNA, 8);

        ConfrontoEquitaService.Riga anna = riga(service().confronta(ULTIMO, 1), ANNA);

        // solo i tre tempi pieni: (6 + 0 + 0) / 3; con la part-time sarebbe 3
        assertEquals(2.0, anna.serali().mediaRuolo(), 0.001);
        assertTrue(anna.serali().squilibrio());
    }

    @Test
    void chiNonHaPiuUnContrattoCompareSoloSeNelPeriodoHaLavorato() throws SQLException {
        anagrafica.add(new Dipendente(9, "Ex", "Verdi", Ruolo.CAMERIERE, null));
        anagrafica.add(new Dipendente(10, "Mai", "Neri", Ruolo.CAMERIERE, null));
        turno(ULTIMO, LUN, Servizio.CENA, 9);

        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 1);

        assertEquals(1, riga(confronto, 9).totale());
        assertEquals(0.0, riga(confronto, 9).serali().mediaRuolo()); // in elenco ma fuori dal confronto
        assertTrue(confronto.righe().stream().noneMatch(r -> r.dipendenteId() == 10));
    }

    // Criterio 5: le assenze non influiscono sul confronto.
    @Test
    void leFerieDiUnCollegaNonFannoSegnalareChiHaLavorato() throws SQLException {
        for (int giorno : new int[]{LUN, MAR, MER, GIO}) turno(ULTIMO, giorno, Servizio.CENA, ANNA);
        for (int giorno : new int[]{VEN, SAB}) turno(ULTIMO, giorno, Servizio.CENA, MARCO);
        ferie(SARA, LUN, DOM);

        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 1);

        // media tra i due presenti: 3. Contando anche Sara sarebbe 2, e Anna risulterebbe in squilibrio
        ConfrontoEquitaService.Riga anna = riga(confronto, ANNA);
        assertEquals(3.0, anna.serali().mediaRuolo(), 0.001);
        assertFalse(anna.serali().squilibrio());
        assertTrue(riga(confronto, SARA).conAssenze());
        assertFalse(riga(confronto, SARA).haSquilibri());
        assertFalse(anna.conAssenze());
    }

    @Test
    void chiEStatoAssenteInParteHaUnaMediaProporzionataAllaPresenza() throws SQLException {
        for (int giorno : new int[]{LUN, MAR, MER}) turno(ULTIMO, giorno, Servizio.CENA, ANNA);
        for (int giorno : new int[]{GIO, VEN, SAB}) turno(ULTIMO, giorno, Servizio.CENA, MARCO);
        ferie(SARA, LUN, GIO); // presente a 2 cene su 6

        ConfrontoEquitaService.Confronto confronto = service().confronta(ULTIMO, 1);

        // 6 turni fatti su 14 presenze (6 + 6 + 2)
        assertEquals(6.0 * 6 / 14, riga(confronto, ANNA).serali().mediaRuolo(), 0.001);
        assertEquals(6.0 * 2 / 14, riga(confronto, SARA).serali().mediaRuolo(), 0.001);
    }

    @Test
    void unTurnoAssegnatoDuranteUnAssenzaNonSiConta() throws SQLException {
        // ferie approvate dopo il salvataggio del piano: Anna e' ancora scritta nel turno di martedi'
        turno(ULTIMO, LUN, Servizio.CENA, ANNA);
        turno(ULTIMO, MAR, Servizio.CENA, ANNA);
        ferie(ANNA, MAR, MAR);

        ConfrontoEquitaService.Riga anna = riga(service().confronta(ULTIMO, 1), ANNA);

        assertEquals(1, anna.serali().turni());
        assertEquals(1, anna.totale());
    }

    @Test
    void unPermessoAPranzoNonToglieLaCena() throws SQLException {
        turno(ULTIMO, LUN, Servizio.PRANZO, MARCO);
        turno(ULTIMO, LUN, Servizio.CENA, ANNA);
        assenze.add(new Assenza(ANNA, ULTIMO.atTime(11, 0), ULTIMO.atTime(13, 0), TipoAssenza.PERMESSO, 1));

        ConfrontoEquitaService.Riga anna = riga(service().confronta(ULTIMO, 1), ANNA);

        assertEquals(1, anna.serali().turni());
        assertTrue(anna.conAssenze());
    }

    @Test
    void rifiutaUnPeriodoNonValido() {
        assertThrows(IllegalArgumentException.class, () -> service().confronta(ULTIMO.plusDays(1), 4));
        assertThrows(IllegalArgumentException.class, () -> service().confronta(ULTIMO, 0));
        assertThrows(IllegalArgumentException.class, () -> service().confronta(ULTIMO, 13));
    }
}
