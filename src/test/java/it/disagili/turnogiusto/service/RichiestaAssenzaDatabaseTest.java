package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.support.DatabaseDisponibilitaSupport;
import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import static org.junit.jupiter.api.Assertions.*;

class RichiestaAssenzaDatabaseTest extends DatabaseDisponibilitaSupport {
    @Test void salvaRileggeEIsolaLeRichiesteSenzaCreareAssenze() throws Exception {
        var io = new Utente(1, "test", TipoUtente.DIPENDENTE, mario, "Mario Test", false);
        var altro = new Utente(2, "altro", TipoUtente.DIPENDENTE, sara, "Sara Test", true);
        var inizio = LocalDateTime.of(2027, 1, 10, 0, 0);
        var service = new RichiestaAssenzaService(new it.disagili.turnogiusto.repository.RichiestaAssenzaRepository(),
            it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026);
        int id = service.invia(io, TipoAssenza.FERIE, inizio, inizio.plusDays(2), "Viaggio");
        var salvata = new RichiestaAssenzaService(new it.disagili.turnogiusto.repository.RichiestaAssenzaRepository(),
            it.disagili.turnogiusto.support.OrologioTest.DICEMBRE_2026).mieRichieste(io).getFirst();
        assertEquals(id, salvata.id());
        assertEquals("Viaggio", salvata.motivo());
        assertEquals(StatoRichiestaAssenza.IN_ATTESA, salvata.stato());
        assertTrue(service.mieRichieste(altro).isEmpty());
        assertTrue(new AssenzaService().disponibile(mario, inizio, inizio.plusDays(2)));
    }
}
