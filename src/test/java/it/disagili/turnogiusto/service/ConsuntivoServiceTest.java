package it.disagili.turnogiusto.service;

import javax.xml.parsers.DocumentBuilderFactory;
import java.util.zip.ZipInputStream;
import java.util.HashMap;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayInputStream;
import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.ConsuntivoRepository;
import it.disagili.turnogiusto.repository.ConsuntivoRepository.Dati;
import it.disagili.turnogiusto.repository.ConsuntivoRepository.TurnoAssegnato;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** US21, US18, US19: conteggio delle ore, straordinari, retribuzioni e file per il consulente. */
class ConsuntivoServiceTest {
    private static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    private static final Utente TITOLARE = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
    private static final Utente DIPENDENTE = new Utente(2, "anna", TipoUtente.DIPENDENTE, 1, "Anna", false);
    private static final YearMonth NOVEMBRE = YearMonth.of(2026, 11);

    private final List<Dipendente> persone = new ArrayList<>(List.of(
            new Dipendente(1, "Anna", "Gialli", Ruolo.CAMERIERE, null)));
    private final List<Contratto> contratti = new ArrayList<>(List.of(contratto(1, 10, "10.00", "2026-01-01", null)));
    private final List<TurnoAssegnato> turni = new ArrayList<>();
    private final List<Assenza> assenze = new ArrayList<>();
    private LocalDate letturaDal;

    private ConsuntivoService servizio(String ora) {
        var repository = new ConsuntivoRepository(() -> { throw new SQLException("non usata"); }) {
            @Override public Dati leggi(LocalDate dal, LocalDate alEscluso) {
                letturaDal = dal;
                return new Dati(persone, contratti, turni, assenze);
            }
        };
        return new ConsuntivoService(repository,
                Clock.fixed(LocalDateTime.parse(ora).atZone(ROMA).toInstant(), ROMA));
    }

    private static Contratto contratto(int dipendente, int ore, String costo, String dal, String al) {
        return new Contratto(1, dipendente, TipoContratto.PART_TIME, ore, new BigDecimal(costo),
                LocalDate.parse(dal), al == null ? null : LocalDate.parse(al));
    }

    private void turno(String inizio, int ore, boolean assente) {
        var i = LocalDateTime.parse(inizio);
        turni.add(new TurnoAssegnato(1, i, i.plusHours(ore), assente ? ore * 60L : 0));
    }

    private ConsuntivoDipendente novembre() throws SQLException {
        return servizio("2026-12-27T12:00").riepilogoMensile(TITOLARE, NOVEMBRE).getFirst();
    }

    @Test void contaSoloITurniTerminatiENonCopertiDaAssenza() throws Exception {
        turno("2026-11-02T10:00", 4, false);
        turno("2026-11-03T10:00", 4, true);
        turno("2026-11-04T10:00", 4, false);
        var riga = servizio("2026-11-04T12:00").oreLavorate(TITOLARE, NOVEMBRE.atDay(1), NOVEMBRE.atEndOfMonth())
                .getFirst();
        assertEquals(1, riga.turni());
        assertEquals(240, riga.minuti());
        assertEquals(new BigDecimal("40.00"), riga.retribuzione());
    }

    @Test void unPermessoParzialeToglieSoloLeSueOre() throws Exception {
        var i = LocalDateTime.parse("2026-11-02T10:00");
        turni.add(new TurnoAssegnato(1, i, i.plusHours(6), 120));
        var riga = novembre();
        assertEquals(240, riga.minuti());
        assertEquals(new BigDecimal("40.00"), riga.retribuzione());
    }

    @Test void oltreLeOreDelContrattoNellaSettimanaEStraordinario() throws Exception {
        turno("2026-11-02T10:00", 6, false);
        turno("2026-11-03T10:00", 6, false);
        turno("2026-11-09T10:00", 6, false);
        var riga = novembre();
        assertEquals(1080, riga.minuti());
        assertEquals(120, riga.minutiStraordinario());
        assertEquals(960, riga.minutiOrdinari());
        assertEquals(new BigDecimal("186.00"), riga.retribuzione());
        assertEquals(new BigDecimal("26.00"), riga.retribuzioneStraordinario());
        assertEquals(new BigDecimal("160.00"), riga.retribuzioneOrdinaria());
    }

    @Test void laSettimanaACavalloContaAncheIlMesePrecedenteMaNonLoPaga() throws Exception {
        turno("2026-10-31T10:00", 8, false);
        turno("2026-11-01T10:00", 8, false);
        var riga = novembre();
        assertEquals(LocalDate.of(2026, 10, 26), letturaDal);
        assertEquals(480, riga.minuti());
        assertEquals(360, riga.minutiStraordinario());
    }

    @Test void ogniTurnoUsaIlContrattoDiQuelGiorno() throws Exception {
        contratti.clear();
        contratti.add(contratto(1, 40, "10.00", "2026-01-01", "2026-11-15"));
        contratti.add(contratto(1, 40, "12.50", "2026-11-16", null));
        turno("2026-11-10T10:00", 4, false);
        turno("2026-11-20T10:00", 4, false);
        assertEquals(new BigDecimal("90.00"), novembre().retribuzione());
    }

    private void assenza(TipoAssenza tipo, String inizio, String fine) {
        assenze.add(new Assenza(1, LocalDateTime.parse(inizio), LocalDateTime.parse(fine), tipo, 1));
    }

    @Test void loStraordinarioDopoMezzanotteEMaggioratoDelSessantaPerCento() throws Exception {
        turno("2026-11-02T10:00", 10, false);
        turno("2026-11-03T18:00", 7, false);
        // 7 ore di straordinario: 6 diurne al 30% e 1 notturna al 60%.
        assertEquals(new BigDecimal("94.00"), novembre().retribuzioneStraordinario());
    }

    @Test void ferieEPermessiMaturanoOgniMeseSiAccumulanoInProporzioneAlleOre() {
        var pieno = List.of(contratto(1, 40, "10.00", "2026-01-01", null));
        assertEquals(26 * 400, MaturazioneFerie.maturatoFerie(pieno, YearMonth.of(2026, 12)));
        assertEquals(104 * 60, MaturazioneFerie.maturatoPermessi(pieno, YearMonth.of(2026, 12)));
        assertEquals(2 * 104 * 60, MaturazioneFerie.maturatoPermessi(pieno, YearMonth.of(2027, 12)));
        var meta = List.of(contratto(1, 20, "10.00", "2026-01-20", null));
        assertEquals(0, MaturazioneFerie.maturatoPermessi(meta, YearMonth.of(2026, 1)));
        assertEquals(260, MaturazioneFerie.maturatoPermessi(meta, YearMonth.of(2026, 2)));
    }

    @Test void unaSettimanaDiFerieValeLeOreDelContrattoEVienePagata() throws Exception {
        assenza(TipoAssenza.FERIE, "2026-11-02T00:00", "2026-11-09T00:00");
        var riga = novembre();
        assertEquals(600, riga.ferie().minutiFerie());
        assertEquals(new BigDecimal("100.00"), riga.ferie().paga());
        assertEquals(new BigDecimal("100.00"), riga.retribuzione());
        assertEquals(0, riga.retribuzioneOrdinaria().signum());
        assertEquals(MaturazioneFerie.maturatoFerie(contratti, NOVEMBRE) - 600, riga.ferie().saldoFerie());
    }

    @Test void oltreIlMaturatoIlPermessoNonSiPaga() throws Exception {
        contratti.set(0, contratto(1, 10, "10.00", "2026-11-01", null));
        // A novembre un 10 ore ha maturato 130 minuti di permesso.
        assenza(TipoAssenza.PERMESSO, "2026-11-10T10:00", "2026-11-10T13:00");
        var riga = novembre();
        assertEquals(130, riga.ferie().minutiPermesso());
        assertEquals(50, riga.ferie().minutiNonCoperti());
        assertEquals(new BigDecimal("21.67"), riga.retribuzione());
        assertEquals(0, riga.ferie().saldoPermessi());
    }

    @Test void leFerieFutureNonSiPaganoAncora() throws Exception {
        assenza(TipoAssenza.FERIE, "2026-11-20T00:00", "2026-11-21T00:00");
        var riga = servizio("2026-11-10T12:00").riepilogoMensile(TITOLARE, NOVEMBRE).getFirst();
        assertEquals(0, riga.ferie().minutiFerie());
    }

    @Test void trattenuteEBonusSulLordoMensile() {
        var basso = Tassazione.mensili(new BigDecimal("525.00"));
        assertEquals(new BigDecimal("48.25"), basso.inps());
        assertEquals(0, basso.irpef().signum());
        assertEquals(new BigDecimal("33.85"), basso.bonus());
        assertEquals(new BigDecimal("510.60"), basso.netto());
        var alto = Tassazione.mensili(new BigDecimal("3000.00"));
        assertEquals(new BigDecimal("275.70"), alto.inps());
        assertTrue(alto.irpef().signum() > 0);
        assertEquals(0, alto.bonus().signum());
        assertEquals(alto.netto(), new BigDecimal("3000.00").subtract(alto.inps()).subtract(alto.irpef()));
        assertEquals(0, Tassazione.mensili(BigDecimal.ZERO).netto().signum());
    }

    @Test void unTurnoSenzaContrattoContaLeOreEVieneSegnalato() throws Exception {
        contratti.clear();
        turno("2026-11-10T10:00", 4, false);
        var riga = novembre();
        assertEquals(240, riga.minuti());
        assertEquals(1, riga.turniSenzaContratto());
        assertEquals(0, riga.retribuzione().signum());
    }

    @Test void chiEInForzaCompareConZeroOreEChiNonLoENonCompare() throws Exception {
        persone.add(new Dipendente(2, "Ex", "Collega", Ruolo.CUOCO, null));
        contratti.add(contratto(2, 40, "10.00", "2025-01-01", "2025-12-31"));
        var righe = servizio("2026-12-27T12:00").riepilogoMensile(TITOLARE, NOVEMBRE);
        assertEquals(1, righe.size());
        assertEquals(0, righe.getFirst().minuti());
    }

    @Test void soloIlTitolareEUnPeriodoValido() {
        var servizio = servizio("2026-12-27T12:00");
        assertThrows(SecurityException.class, () -> servizio.riepilogoMensile(DIPENDENTE, NOVEMBRE));
        assertThrows(SecurityException.class,
                () -> servizio.oreLavorate(null, NOVEMBRE.atDay(1), NOVEMBRE.atEndOfMonth()));
        assertThrows(IllegalArgumentException.class,
                () -> servizio.oreLavorate(TITOLARE, NOVEMBRE.atDay(2), NOVEMBRE.atDay(1)));
    }

    @Test void ilMeseEConclusoDopoLUltimaCena() {
        assertFalse(servizio("2026-12-01T00:15").concluso(NOVEMBRE));
        assertTrue(servizio("2026-12-01T07:00").concluso(NOVEMBRE));
    }

    @Test void ilResocontoExcelHaDueFogliConNumeriVeriENessunaFormula() throws Exception {
        persone.set(0, new Dipendente(1, "=CMD()", "De;Santis", Ruolo.CAMERIERE, null));
        turno("2026-11-02T10:00", 6, false);
        turno("2026-11-03T10:00", 6, false);
        var fogli = new HashMap<String, String>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(
                ResocontoConsulente.excel(NOVEMBRE, List.of(novembre()), true)))) {
            for (var voce = zip.getNextEntry(); voce != null; voce = zip.getNextEntry()) {
                var xml = zip.readAllBytes();
                // Ogni parte del file deve essere XML valido, altrimenti Excel rifiuta di aprirlo.
                DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
                fogli.put(voce.getName(), new String(xml, StandardCharsets.UTF_8));
            }
        }
        var riepilogo = fogli.get("xl/worksheets/sheet1.xml");
        var dettaglio = fogli.get("xl/worksheets/sheet2.xml");
        assertTrue(riepilogo.contains("Retribuzioni di novembre 2026 (definitivo)"));
        assertTrue(riepilogo.contains("<v>126.00</v>"), "lordo scritto come numero");
        assertTrue(riepilogo.contains("<v>122.54</v>"), "netto scritto come numero");
        assertTrue(dettaglio.contains("<v>26.00</v>"), "straordinari separati");
        assertTrue(riepilogo.contains("=CMD()"));
        assertFalse(riepilogo.contains("<f>"));
    }
}
