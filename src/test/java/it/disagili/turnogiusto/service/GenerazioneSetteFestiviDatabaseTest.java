package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.SuggerimentoAssunzione;
import it.disagili.turnogiusto.repository.PianoRepository;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

/** Prova di carico in sola lettura: nessun piano o assunzione viene salvato. */
@Tag("database")
class GenerazioneSetteFestiviDatabaseTest {
    @Test void generaSetteFestiviConConsigliEsatti() throws Exception {
        LocalDate lunedi = LocalDate.parse(System.getProperty("turnogiusto.settimanaStress", "2026-11-23"));
        var festivi = lunedi.datesUntil(lunedi.plusWeeks(1)).collect(Collectors.toSet());
        long partenza = System.nanoTime();
        var esito = GenerazioneTurniService.conVincoli().generaPerRuolo(lunedi, festivi,
                new PianoRepository().trovaConfinanti(lunedi));
        double secondi = (System.nanoTime() - partenza) / 1_000_000_000.0;
        assertTrue(esito.controlloEseguito());
        assertTrue(esito.violazioni().isEmpty(), esito.violazioni().toString());
        assertTrue(esito.problemiCopertura().isEmpty(), esito.problemiCopertura().toString());
        assertEquals(esito.piano().turni().stream().filter(t -> t.postiScoperti() > 0)
                        .map(t -> t.ruolo()).collect(Collectors.toSet()),
                esito.assunzioni().stream().map(SuggerimentoAssunzione::ruolo).collect(Collectors.toSet()));
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target", "generazione-sette-festivi.txt"),
                "Settimana: " + lunedi + "; tutti i giorni festivi\nSecondi: " + secondi
                        + "\nPosti scoperti: " + esito.piano().postiScoperti() + "\n"
                        + esito.assunzioni().stream().map(SuggerimentoAssunzione::descrizione).collect(Collectors.joining("\n")));
    }
}
