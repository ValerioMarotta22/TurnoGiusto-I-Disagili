package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Prove senza database: le assenze possono cambiare mentre il titolare modifica il piano. */
class ModificaPianoAssenzeTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 12, 21);
    private final List<Assenza> periodi = new ArrayList<>();
    private final List<Dipendente> persone = new ArrayList<>();
    private PianoSettimanale salvato;
    private Set<LocalDate> festiviSalvati;
    private boolean erroreLettura;
    private final AssenzaService assenze = new AssenzaService(new AssenzaRepository() {
        @Override public List<Assenza> trovaNelPeriodo(LocalDateTime inizio, LocalDateTime fine) throws SQLException {
            if (erroreLettura) throw new SQLException("Assenze non leggibili");
            return periodi.stream().filter(a -> a.siSovrappone(inizio, fine)).toList();
        }
    });
    private final ModificaPianoService service = new ModificaPianoService(new PianoRepository() {
        @Override public List<AssegnazioneTurno> trovaConfinanti(LocalDate data) { return List.of(); }
        @Override public void salva(PianoSettimanale p) { salvato = p; }
        @Override public void salva(PianoSettimanale p, Set<LocalDate> festivi) { salvato = p; festiviSalvati = festivi; }
    }, new DipendenteRepository() {
        @Override public List<Dipendente> trovaTutti(LocalDate data) { return persone; }
    }, (p, c) -> List.of(), null, assenze);

    @Test void ferieEscludonoICandidatiDiOgniRuoloESostituireCambiaSoltantoIlPostoScelto() throws Exception {
        List<Turno> turni = new ArrayList<>();
        int id = 1;
        for (Ruolo ruolo : Ruolo.values()) {
            persone.add(persona(id, ruolo));
            persone.add(persona(id + 1, ruolo));
            persone.add(persona(id + 2, ruolo));
            turni.add(turno(ruolo, LUNEDI.plusDays(3), Servizio.CENA, id));
            periodi.add(new Assenza(id + 1, LUNEDI.plusDays(3).atStartOfDay(),
                    LUNEDI.plusDays(5).atStartOfDay(), TipoAssenza.FERIE, id));
            id += 3;
        }
        var originale = new PianoSettimanale(LUNEDI, turni);
        for (int i = 0; i < turni.size(); i++) {
            Turno riga = turni.get(i);
            int vecchio = i * 3 + 1;
            assertEquals(List.of(vecchio + 2), service.candidati(originale, riga).stream().map(Dipendente::getId).toList());
            assertThrows(ModificaPianoException.class, () -> service.sostituisci(originale, riga, vecchio, vecchio + 1));
            var nuovo = service.sostituisci(originale, riga, vecchio, vecchio + 2).piano();
            for (int j = 0; j < turni.size(); j++) {
                if (i != j) assertEquals(originale.turni().get(j), nuovo.turni().get(j));
            }
            assertEquals(riga.ruolo(), nuovo.turni().get(i).ruolo());
            assertEquals(riga.inizio(), nuovo.turni().get(i).inizio());
            assertEquals(riga.fine(), nuovo.turni().get(i).fine());
            assertEquals(riga.postiRichiesti(), nuovo.turni().get(i).postiRichiesti());
            assertEquals(vecchio, originale.turni().get(i).assegnazioni().getFirst().dipendenteId());
            int altroRuolo = ((i + 1) % turni.size()) * 3 + 3;
            assertThrows(ModificaPianoException.class, () -> service.sostituisci(originale, riga, vecchio, altroRuolo));
        }
    }

    @Test void permessoOrarioBloccaSoloITurniSovrappostiAncheDopoMezzanotte() throws Exception {
        persone.add(persona(1, Ruolo.CAMERIERE));
        Turno pranzo = turno(Ruolo.CAMERIERE, LUNEDI.plusDays(6), Servizio.PRANZO);
        Turno cena = turno(Ruolo.CAMERIERE, LUNEDI.plusDays(6), Servizio.CENA);
        var piano = new PianoSettimanale(LUNEDI, List.of(pranzo, cena));
        var inizio = LUNEDI.plusWeeks(1).atTime(0, 15);
        periodi.add(new Assenza(1, inizio, inizio.plusHours(1), TipoAssenza.PERMESSO, 1));
        assertEquals(1, service.candidati(piano, pranzo).size());
        assertTrue(service.candidati(piano, cena).isEmpty());
        assertThrows(ModificaPianoException.class, () -> service.assegnaAlPostoScoperto(piano, cena, 1));
        assertEquals(periodi, service.assenzeSettimana(LUNEDI, piano));
        assertTrue(service.assenzeSettimana(LUNEDI.minusWeeks(1), null).isEmpty());
        // Fine esclusa: un permesso che comincia esattamente dopo il turno non lo blocca.
        periodi.set(0, new Assenza(1, cena.fine(), cena.fine().plusHours(1), TipoAssenza.PERMESSO, 1));
        assertEquals(1, service.candidati(piano, cena).size());
    }

    @Test void unaNuovaApprovazioneBloccaSceltaObsoletaESalvataggioSenzaCancellareIlPiano() throws Exception {
        persone.add(persona(1, Ruolo.CUOCO));
        persone.add(persona(2, Ruolo.CUOCO));
        Turno riga = turno(Ruolo.CUOCO, LUNEDI.plusDays(3), Servizio.CENA, 1);
        var originale = new PianoSettimanale(LUNEDI, List.of(riga));
        assertEquals(2, service.candidati(originale, riga).getFirst().getId());
        var cambiato = service.sostituisci(originale, riga, 1, 2).piano();
        periodi.add(new Assenza(2, riga.inizio(), riga.fine(), TipoAssenza.PERMESSO, 2));
        assertThrows(ModificaPianoException.class, () -> service.sostituisci(originale, riga, 1, 2));
        assertTrue(service.verifica(cambiato).violazioni().stream().anyMatch(v -> v.contains("Assenza da risolvere")));
        assertThrows(IllegalStateException.class, () -> service.salva(cambiato));
        assertThrows(IllegalStateException.class, () -> service.salva(cambiato, Set.of(LUNEDI.plusDays(3))));
        assertNull(salvato);
        // Si puo correggere l'assegnazione mantenendo il resto del piano e i festivi.
        var corretto = service.sostituisci(cambiato, cambiato.turni().getFirst(), 2, 1).piano();
        var festivi = Set.of(LUNEDI.plusDays(3), LUNEDI.plusDays(4));
        service.salva(corretto, festivi);
        assertEquals(corretto, salvato);
        assertEquals(festivi, festiviSalvati);
    }

    @Test void apertoIlPianoIlCaposalaAssenteVieneSegnalatoFinoAllaNuovaScelta() throws Exception {
        persone.add(persona(1, Ruolo.CAMERIERE));
        persone.add(persona(2, Ruolo.CAMERIERE));
        persone.add(persona(3, Ruolo.CAMERIERE));
        LocalDate giorno = LUNEDI.plusDays(3);
        Turno riga = turno(Ruolo.CAMERIERE, giorno, Servizio.CENA, 1, 2);
        var piano = new PianoSettimanale(LUNEDI, List.of(riga),
                List.of(new AssegnazioneCaposala(giorno, Servizio.CENA, 1)));
        assertTrue(service.verifica(piano).violazioni().stream().noneMatch(v -> v.contains("caposala")));

        periodi.add(new Assenza(1, giorno.atStartOfDay(), giorno.plusDays(1).atStartOfDay(),
                TipoAssenza.MALATTIA, 1));
        String avviso = avvisoCaposala(piano);
        assertTrue(avviso.contains("manca il caposala: Persona 1 Test è assente"), avviso);
        assertTrue(avviso.contains("Possono sostituirlo: Persona 2 Test."), avviso);

        // Sostituito nel turno: l'incarico va ancora affidato a qualcuno.
        var sostituito = service.sostituisci(piano, riga, 1, 3).piano();
        assertTrue(avvisoCaposala(sostituito).contains("Persona 2 Test, Persona 3 Test."));

        var deciso = new CaposalaService().assegna(sostituito, giorno, Servizio.CENA,
                persone.get(2), periodi);
        assertTrue(service.verifica(deciso).violazioni().stream().noneMatch(v -> v.contains("caposala")));
    }

    private String avvisoCaposala(PianoSettimanale piano) throws SQLException {
        return service.verifica(piano).violazioni().stream().filter(v -> v.contains("caposala"))
                .findFirst().orElseThrow();
    }

    @Test void assenzeNonLeggibiliNonDiventanoDisponibilitaImplicite() {
        persone.add(persona(1, Ruolo.CUOCO));
        Turno riga = turno(Ruolo.CUOCO, LUNEDI, Servizio.PRANZO);
        var piano = new PianoSettimanale(LUNEDI, List.of(riga));
        erroreLettura = true;
        assertThrows(SQLException.class, () -> service.candidati(piano, riga));
        assertThrows(SQLException.class, () -> service.assegnaAlPostoScoperto(piano, riga, 1));
        assertThrows(SQLException.class, () -> service.salva(piano));
        assertNull(salvato);
    }

    private Dipendente persona(int id, Ruolo ruolo) {
        return new Dipendente(id, "Persona " + id, "Test", ruolo,
                new Contratto(id, id, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, LUNEDI.minusDays(1), null));
    }

    private Turno turno(Ruolo ruolo, LocalDate giorno, Servizio servizio, int... id) {
        var orario = OrariTurni.per(ruolo, servizio);
        var inizio = giorno.atTime(orario.inizio());
        var fine = orario.fineDelServizio(giorno);
        return new Turno(servizio, ruolo, inizio, fine, 1,
                Arrays.stream(id).mapToObj(i -> new AssegnazioneTurno(i, inizio, fine)).toList());
    }
}
