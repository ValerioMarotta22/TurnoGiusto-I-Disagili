package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class PropostaSostituzioneTest {
    private final LocalDateTime inizio = LocalDateTime.of(2027, 1, 17, 18, 0);
    private final PostoAssegnato cena = new PostoAssegnato(1, 1, 4, "Anna", Ruolo.CAMERIERE,
            Servizio.CENA, inizio, inizio.plusMinutes(390), 2, true, false);

    @Test void domenicaContaAncheLaCodaNotturnaMaSoloIlNuovoEccesso() {
        assertEquals(LocalDate.of(2027, 1, 11), cena.lunedi());
        assertEquals(0, proposta(2010).minutiStraordinario());
        assertEquals(1, proposta(2011).minutiStraordinario());
        assertEquals(390, proposta(2400).minutiStraordinario());
        assertEquals(390, proposta(2500).minutiStraordinario());
        assertEquals(2890, proposta(2500).minutiDopo());
    }

    @Test void servonoPersoneDiverseEMinutiValidi() {
        assertThrows(IllegalArgumentException.class, () -> new PropostaSostituzione(cena, 4, "Anna", 0, 2400));
        assertThrows(IllegalArgumentException.class, () -> proposta(-1));
        assertThrows(IllegalArgumentException.class, () -> new PropostaSostituzione(cena, 3, "Leo", 0, 0));
    }

    private PropostaSostituzione proposta(long minuti) {
        return new PropostaSostituzione(cena, 3, "Leo", minuti, 2400);
    }
}
