package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;
import it.disagili.turnogiusto.support.AssenzeInMemoria;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CoperturaRichiestaServiceTest {
    private static final LocalDate LUNEDI = LocalDate.of(2027, 1, 11);
    private final Utente titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Test", false);

    @Test void trovaUnSostitutoSenzaModificarePianoOAssenze() throws Exception {
        var turno = turno(LUNEDI.atTime(12, 0), LUNEDI.atTime(16, 0), 1);
        var piano = new PianoSettimanale(LUNEDI, List.of(turno));
        var esito = service(Map.of(LUNEDI, piano), List.of(persona(1), persona(2)))
                .verifica(titolare, richiesta(LUNEDI.atStartOfDay(), LUNEDI.plusDays(1).atStartOfDay()));
        assertEquals(CoperturaRichiestaService.Stato.COPERTO, esito.stato());
        assertEquals(1, esito.settimane().getFirst().turniDaRiassegnare());
        assertEquals(1, piano.assegnazioni().getFirst().dipendenteId());
    }

    @Test void nonBastaContareLePersoneSeIlSostitutoHaGiaUnaAssenza() throws Exception {
        var piano = new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI.atTime(12, 0), LUNEDI.atTime(16, 0), 1)));
        var assenza = new Assenza(2, LUNEDI.atStartOfDay(), LUNEDI.plusDays(1).atStartOfDay(), TipoAssenza.MALATTIA, 5);
        var esito = service(Map.of(LUNEDI, piano), List.of(persona(1), persona(2)), assenza)
                .verifica(titolare, richiesta(LUNEDI.atStartOfDay(), LUNEDI.plusDays(1).atStartOfDay()));
        assertEquals(CoperturaRichiestaService.Stato.NON_COPERTO, esito.stato());
        assertTrue(String.join(" ", esito.settimane().getFirst().dettagli()).contains(Ruolo.CAMERIERE.toString()));
    }

    @Test void rispettaGliOrariSalvatiEIlRiposoDaiTurniConfinanti() throws Exception {
        var piano = new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI.atTime(10, 0), LUNEDI.atTime(14, 0), 1)));
        var repo = repository(Map.of(LUNEDI, piano), List.of(new AssegnazioneTurno(2,
                LUNEDI.minusDays(1).atTime(18, 0), LUNEDI.atStartOfDay())));
        var esito = new CoperturaRichiestaService(repo, generatore(List.of(persona(1), persona(2))))
                .verifica(titolare, richiesta(LUNEDI.atStartOfDay(), LUNEDI.plusDays(1).atStartOfDay()));
        assertEquals(CoperturaRichiestaService.Stato.NON_COPERTO, esito.stato());
    }

    @Test void ilPermessoAdiacenteAlTurnoNonLoScopre() throws Exception {
        var piano = new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI.atTime(12, 0), LUNEDI.atTime(16, 0), 1)));
        var esito = service(Map.of(LUNEDI, piano), List.of(persona(1)))
                .verifica(titolare, richiesta(LUNEDI.atTime(16, 0), LUNEDI.atTime(17, 0)));
        assertEquals(CoperturaRichiestaService.Stato.COPERTO, esito.stato());
        assertEquals(0, esito.settimane().getFirst().turniDaRiassegnare());
    }

    @Test void comprendeLaCenaDellaDomenicaCheFinisceDuranteIlPermessoDelLunedi() throws Exception {
        var domenica = turno(LUNEDI.minusDays(1).atTime(18, 0), LUNEDI.atTime(0, 30), 1);
        var precedente = new PianoSettimanale(LUNEDI.minusWeeks(1), List.of(domenica));
        var attuale = new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI.atTime(12, 0), LUNEDI.atTime(16, 0), 1)));
        var esito = service(Map.of(LUNEDI, attuale, LUNEDI.minusWeeks(1), precedente), List.of(persona(1)))
                .verifica(titolare, richiesta(LUNEDI.atStartOfDay(), LUNEDI.atTime(0, 15)));
        assertEquals(2, esito.settimane().size());
        assertEquals(CoperturaRichiestaService.Stato.NON_COPERTO, esito.settimane().getFirst().stato());
        assertEquals(CoperturaRichiestaService.Stato.DA_VERIFICARE, esito.stato());
    }

    @Test void senzaPianoLaSimulazioneOrdinariaRimaneProvvisoria() throws Exception {
        var esito = service(Map.of(), List.of(persona(1), persona(2), persona(3)))
                .verifica(titolare, richiesta(LUNEDI.atStartOfDay(), LUNEDI.plusDays(1).atStartOfDay()));
        assertEquals(CoperturaRichiestaService.Stato.DA_VERIFICARE, esito.stato());
        assertFalse(esito.settimane().getFirst().pianoSalvato());
        assertTrue(String.join(" ", esito.settimane().getFirst().dettagli()).contains("senza festivi"));
    }

    @Test void includeTutteLeSettimaneMaNonQuellaDellaFineEsclusa() throws Exception {
        var esito = service(Map.of(), List.of(persona(1), persona(2), persona(3)))
                .verifica(titolare, richiesta(LUNEDI.atStartOfDay(), LUNEDI.plusWeeks(2).atStartOfDay()));
        assertEquals(List.of(LUNEDI, LUNEDI.plusWeeks(1)), esito.settimane().stream().map(CoperturaRichiestaService.Settimana::lunedi).toList());
    }

    @Test void erroreDiLetturaNonDiventaCoperturaPositivaENonLeggePerUnDipendente() {
        var service = new CoperturaRichiestaService(new PianoRepository() {
            @Override public Optional<PianoSettimanale> trova(LocalDate data) throws SQLException { throw new SQLException("offline"); }
        }, generatore(List.of()));
        var richiesta = richiesta(LUNEDI.atStartOfDay(), LUNEDI.plusDays(1).atStartOfDay());
        assertThrows(SQLException.class, () -> service.verifica(titolare, richiesta));
        assertThrows(SecurityException.class, () -> service.verifica(new Utente(2, "dipendente", TipoUtente.DIPENDENTE, 1, "Test", false), richiesta));
    }

    private RichiestaAssenza richiesta(LocalDateTime da, LocalDateTime a) {
        return new RichiestaAssenza(10, 1, "Test", TipoAssenza.PERMESSO, da, a, "", StatoRichiestaAssenza.IN_ATTESA, "");
    }
    private Turno turno(LocalDateTime da, LocalDateTime a, int id) {
        return new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, da, a, 1, List.of(new AssegnazioneTurno(id, da, a)));
    }
    private Dipendente persona(int id) {
        return new Dipendente(id, "Persona", "Test", Ruolo.CAMERIERE,
                new Contratto(id, id, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, LUNEDI.minusYears(1), null));
    }
    private CoperturaRichiestaService service(Map<LocalDate, PianoSettimanale> piani, List<Dipendente> persone, Assenza... assenze) {
        return new CoperturaRichiestaService(repository(piani, List.of()), generatore(persone, assenze));
    }
    private PianoRepository repository(Map<LocalDate, PianoSettimanale> piani, List<AssegnazioneTurno> confinanti) {
        return new PianoRepository() {
            @Override public Optional<PianoSettimanale> trova(LocalDate data) { return Optional.ofNullable(piani.get(data)); }
            @Override public List<AssegnazioneTurno> trovaConfinanti(LocalDate data) { return confinanti; }
            @Override public void salva(PianoSettimanale piano) { fail("L'anteprima non salva piani"); }
        };
    }
    private GenerazioneTurniService generatore(List<Dipendente> persone, Assenza... assenze) {
        return new GenerazioneTurniService(new FabbisognoRepository() {
            @Override public List<Fabbisogno> trovaTutti() { return List.of(new Fabbisogno(Ruolo.CAMERIERE, TipoGiorno.FERIALE, Servizio.PRANZO, 1)); }
        }, new DipendenteRepository() {
            @Override public List<Dipendente> trovaTutti(LocalDate data) { return persone; }
        }, new DisponibilitaRepository(), new VerificatoreVincoliUS07(), AssenzeInMemoria.service(assenze));
    }
}
