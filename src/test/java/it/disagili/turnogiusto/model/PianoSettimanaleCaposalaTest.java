package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Prove in memoria degli incarichi: nessun database o toolkit JavaFX necessario. */
class PianoSettimanaleCaposalaTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 11, 30);

    @Test
    void ilCostruttoreEsistenteCreaUnPianoSenzaCaposala() {
        assertTrue(new PianoSettimanale(LUNEDI, List.of()).caposala().isEmpty());
    }

    @Test
    void distingueServiziEGiorniInclusaLaDomenica() {
        var incarichi = List.of(incarico(LUNEDI, Servizio.PRANZO, 5),
                incarico(LUNEDI, Servizio.CENA, 6),
                incarico(LUNEDI.plusDays(6), Servizio.CENA, 5));
        assertEquals(incarichi, new PianoSettimanale(LUNEDI, List.of(), incarichi).caposala());
    }

    @Test
    void rifiutaDueIncarichiNelloStessoServizioAnchePerLaStessaPersona() {
        for (int secondoId : new int[]{5, 6}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new PianoSettimanale(LUNEDI, List.of(), List.of(
                            incarico(LUNEDI, Servizio.CENA, 5),
                            incarico(LUNEDI, Servizio.CENA, secondoId))));
        }
    }

    @Test
    void rifiutaIncarichiPrimaODopoLaSettimana() {
        for (LocalDate giorno : List.of(LUNEDI.minusDays(1), LUNEDI.plusWeeks(1))) {
            assertThrows(IllegalArgumentException.class,
                    () -> new PianoSettimanale(LUNEDI, List.of(),
                            List.of(incarico(giorno, Servizio.CENA, 5))));
        }
    }

    @Test
    void proteggeGliIncarichiDaModificheEsterne() {
        var originale = incarico(LUNEDI, Servizio.PRANZO, 5);
        var lista = new ArrayList<>(List.of(originale));
        var piano = new PianoSettimanale(LUNEDI, List.of(), lista);
        lista.clear();
        assertEquals(List.of(originale), piano.caposala());
        assertThrows(UnsupportedOperationException.class, () -> piano.caposala().clear());
    }

    @Test
    void ilCaposalaNonAumentaLeAssegnazioniONonCopreUnPostoAggiuntivo() {
        var inizio = LUNEDI.atTime(11, 30);
        var fine = LUNEDI.atTime(16, 0);
        var assegnazione = new AssegnazioneTurno(5, inizio, fine);
        var turno = new Turno(Servizio.PRANZO, Ruolo.CAMERIERE, inizio, fine,
                2, List.of(assegnazione));
        var piano = new PianoSettimanale(LUNEDI, List.of(turno),
                List.of(incarico(LUNEDI, Servizio.PRANZO, 5)));
        // Un cameriere su due posti: l'incarico non copre il secondo posto.
        assertEquals(List.of(assegnazione), piano.assegnazioni());
        assertEquals(1, piano.postiScoperti());
    }

    @Test
    void conservaUnIncaricoSenzaPersonaNelTurnoPerConsentireLavviso() {
        // Il modello conserva il riferimento; il service segnalera la riassegnazione.
        var incarico = incarico(LUNEDI, Servizio.CENA, 5);
        var piano = new PianoSettimanale(LUNEDI, List.of(), List.of(incarico));
        assertEquals(List.of(incarico), piano.caposala());
        assertTrue(piano.assegnazioni().isEmpty());
    }

    private static AssegnazioneCaposala incarico(LocalDate giorno, Servizio servizio, int id) {
        return new AssegnazioneCaposala(giorno, servizio, id);
    }
}
