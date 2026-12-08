package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import it.disagili.turnogiusto.support.AssenzeInMemoria;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class GenerazioneAssenzeTest {
    private final LocalDate lunedi = LocalDate.of(2026, 12, 7);

    @Test
    void escludeOgniTipoDiAssenzaAncheNellOttimizzatoreENelTurnoNotturnoDiDomenica() throws Exception {
        for (TipoAssenza tipo : TipoAssenza.values()) {
            var assenza = new Assenza(1, lunedi.plusWeeks(1).atStartOfDay(),
                    lunedi.plusWeeks(1).atTime(1, 0), tipo, 10);
            var generatore = new GenerazioneTurniService(new FabbisognoRepository() {
                @Override public List<Fabbisogno> trovaTutti() {
                    return List.of(new Fabbisogno(Ruolo.CAMERIERE, TipoGiorno.FESTIVO, Servizio.CENA, 2));
                }
            }, new DipendenteRepository() {
                @Override public List<Dipendente> trovaTutti(LocalDate data) {
                    return List.of(persona(1), persona(2));
                }
            }, new DisponibilitaRepository(), null, AssenzeInMemoria.service(assenza));
            var piano = generatore.genera(lunedi, Map.of(
                    Servizio.PRANZO, new OrarioServizio(LocalTime.NOON, LocalTime.of(15, 0)),
                    Servizio.CENA, new OrarioServizio(LocalTime.of(18, 0), LocalTime.of(2, 0))),
                    Set.of(lunedi.plusDays(6)), List.of()).piano();
            assertEquals(List.of(2), piano.assegnazioni().stream().map(AssegnazioneTurno::dipendenteId).toList());
            assertEquals(1, piano.postiScoperti());
        }
    }

    @Test
    void intervalliAdiacentiNonSiSovrappongonoEIlControlloDistingueIDipendenti() throws Exception {
        var da = lunedi.atTime(12, 0);
        var a = lunedi.atTime(14, 0);
        var assenza = new Assenza(1, da, a, TipoAssenza.PERMESSO, 1);
        var service = AssenzeInMemoria.service(assenza);
        assertTrue(service.disponibile(1, a, a.plusHours(1)));
        assertTrue(service.disponibile(1, da.minusHours(1), da));
        assertFalse(service.disponibile(1, da.minusHours(1), da.plusMinutes(1)));
        assertTrue(service.disponibile(2, da, a));
        assertThrows(IllegalArgumentException.class, () -> new Assenza(1, a, da, TipoAssenza.FERIE, 1));
    }

    private Dipendente persona(int id) {
        return new Dipendente(id, "Nome", "Test", Ruolo.CAMERIERE,
                new Contratto(id, id, TipoContratto.FULL_TIME, 40, BigDecimal.TEN, lunedi, null));
    }
}
