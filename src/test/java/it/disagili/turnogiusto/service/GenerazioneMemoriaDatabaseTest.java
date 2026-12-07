package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.repository.PianoRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

/** Riproduzione del caso segnalato: sole letture, nessun piano salvato o dipendente creato. */
@Tag("database")
class GenerazioneMemoriaDatabaseTest {
    @Test void settimana17Novembre2025ConQuattroFestivi() throws Exception {
        LocalDate lunedi = LocalDate.of(2025, 11, 17);
        Set<LocalDate> festivi = Set.of(lunedi.plusDays(1), lunedi.plusDays(2), lunedi.plusDays(3), lunedi.plusDays(4));
        var esito = GenerazioneTurniService.conVincoli().generaPerRuolo(lunedi, festivi,
                new PianoRepository().trovaConfinanti(lunedi));
        assertTrue(esito.controlloEseguito());
        assertTrue(esito.violazioni().isEmpty(), esito.violazioni().toString());
        assertTrue(esito.problemiCopertura().isEmpty(), esito.problemiCopertura().toString());
        assertEquals(lunedi, esito.piano().inizioSettimana());
        Set<Ruolo> scoperti = esito.piano().turni().stream().filter(t -> t.postiScoperti() > 0)
                .map(t -> t.ruolo()).collect(Collectors.toSet());
        assertEquals(scoperti, esito.assunzioni().stream().map(a -> a.ruolo()).collect(Collectors.toSet()));
    }
}
