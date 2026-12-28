package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static it.disagili.turnogiusto.model.VoceStoricoScambio.Incarichi.*;
import static it.disagili.turnogiusto.repository.StoricoScambiRepository.incarichi;
import static org.junit.jupiter.api.Assertions.*;

class StoricoScambiRepositoryTest {
    private RichiestaScambio richiesta(StatoScambio stato) {
        var giorno = LocalDate.of(2027,1,11);
        boolean decisa = stato == StatoScambio.APPROVATO || stato == StatoScambio.RIFIUTATO;
        return new RichiestaScambio(17, 5, 8, new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE,
                giorno.atTime(11,30), giorno.atTime(16,0)), new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE,
                giorno.atTime(18,0), giorno.plusDays(1).atTime(0,30)), stato,
                giorno.minusDays(1).atStartOfDay(), null, decisa ? 42 : null,
                decisa ? giorno.atStartOfDay() : null, stato == StatoScambio.RIFIUTATO ? "Motivo" : null);
    }

    @Test void gliIncarichiAttualiNonRiscrivonoLaStoria() {
        for (var stato : new StatoScambio[]{StatoScambio.APPROVATO, StatoScambio.RIFIUTATO}) {
            assertEquals(ALMENO_UNO, incarichi(richiesta(stato), false, false, "TITOLARE"));
            assertEquals(ORDINARIO, incarichi(richiesta(stato), true, true, "DIPENDENTE"));
        }
        assertEquals(SCONOSCIUTI, incarichi(richiesta(StatoScambio.RIFIUTATO_COLLEGA), true, true, null));
        assertEquals(SCONOSCIUTI, incarichi(richiesta(StatoScambio.SCADUTO), true, false, null));
    }

    @Test void inAttesaSiDistinguonoEntrambiGliIncarichi() {
        var r = richiesta(StatoScambio.IN_ATTESA_COLLEGA);
        assertEquals(ENTRAMBI, incarichi(r, true, true, null));
        assertEquals(RICHIEDENTE, incarichi(r, true, false, null));
        assertEquals(DESTINATARIO, incarichi(r, false, true, null));
        assertEquals(ORDINARIO, incarichi(r, false, false, null));
    }
}
