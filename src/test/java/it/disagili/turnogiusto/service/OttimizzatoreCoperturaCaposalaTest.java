package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AssegnazioneCaposala;
import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.model.Servizio;
import it.disagili.turnogiusto.model.Turno;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Esegue i tre percorsi reali dell'ottimizzatore con controlli in memoria.
 * I predicati guidano le mosse ammesse: non sostituiscono i test dei vincoli US07.
 */
class OttimizzatoreCoperturaCaposalaTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 11, 30);

    @Test
    void aggiungereUnCameriereConservaGliIncarichi() {
        var prima = piano();
        var ottimizzatore = new OttimizzatoreCopertura(List.of(List.of(1), List.of(2)),
                tentativo -> {
                    assertEquals(prima.caposala(), tentativo.caposala());
                    return true;
                });

        var dopo = ottimizzatore.ottimizza(prima);

        assertEquals(List.of(1), id(dopo, 0));
        assertEquals(List.of(2), id(dopo, 1));
        assertEquals(0, dopo.postiScoperti());
        verificaIncarichiEOriginale(prima, dopo);
    }

    @Test
    void scambiareIlCameriereConservaLIncaricoPrecedenteSenzaTrasferirlo() {
        var prima = piano();
        // Il candidato 1 puo lavorare una sola volta: per metterlo a cena
        // bisogna prima sostituirlo con 2 al pranzo.
        var ottimizzatore = new OttimizzatoreCopertura(List.of(List.of(1, 2), List.of(1)),
                tentativo -> {
                    assertEquals(prima.caposala(), tentativo.caposala());
                    return tentativo.assegnazioni().stream().filter(a -> a.dipendenteId() == 1).count() <= 1;
                });

        var dopo = ottimizzatore.ottimizza(prima);

        assertEquals(List.of(2), id(dopo, 0));
        assertEquals(List.of(1), id(dopo, 1));
        assertEquals(0, dopo.postiScoperti());
        verificaIncarichiEOriginale(prima, dopo);
        assertTrue(new CaposalaService().avviso(dopo, LUNEDI, Servizio.PRANZO, List.of())
                .orElseThrow().contains("da riassegnare"));
    }

    @Test
    void spostareAlServizioPiuLungoConservaLIncaricoNelServizioOriginale() {
        var prima = piano();
        // Nessun sostituto disponibile: si ammette una sola assegnazione totale.
        // L'ottimizzatore puo spostare 1 dal pranzo alla cena, che dura di piu.
        var ottimizzatore = new OttimizzatoreCopertura(List.of(List.of(1), List.of(1)),
                tentativo -> {
                    assertEquals(prima.caposala(), tentativo.caposala());
                    return tentativo.assegnazioni().size() <= 1;
                });

        var dopo = ottimizzatore.ottimizza(prima);

        assertTrue(id(dopo, 0).isEmpty());
        assertEquals(List.of(1), id(dopo, 1));
        assertEquals(1, dopo.postiScoperti());
        verificaIncarichiEOriginale(prima, dopo);
    }

    private static PianoSettimanale piano() {
        return new PianoSettimanale(LUNEDI,
                List.of(turno(Servizio.PRANZO, 1), turno(Servizio.CENA)),
                List.of(new AssegnazioneCaposala(LUNEDI, Servizio.PRANZO, 1)));
    }

    private static Turno turno(Servizio servizio, int... dipendenti) {
        var inizio = servizio == Servizio.PRANZO ? LUNEDI.atTime(11, 30) : LUNEDI.atTime(18, 0);
        var fine = servizio == Servizio.PRANZO ? LUNEDI.atTime(16, 0) : LUNEDI.plusDays(1).atTime(0, 30);
        return new Turno(servizio, Ruolo.CAMERIERE, inizio, fine, 1,
                Arrays.stream(dipendenti).mapToObj(id -> new AssegnazioneTurno(id, inizio, fine)).toList());
    }

    private static List<Integer> id(PianoSettimanale piano, int indice) {
        return piano.turni().get(indice).assegnazioni().stream().map(AssegnazioneTurno::dipendenteId).toList();
    }

    private static void verificaIncarichiEOriginale(PianoSettimanale prima, PianoSettimanale dopo) {
        assertEquals(prima.caposala(), dopo.caposala());
        assertEquals(List.of(1), id(prima, 0));
        assertTrue(id(prima, 1).isEmpty());
        assertEquals(1, prima.postiScoperti());
    }
}
