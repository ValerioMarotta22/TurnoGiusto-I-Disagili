package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.StoricoScambiRepository;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class StoricoScambiServiceTest {
    private final LocalDate giorno = LocalDate.of(2027, 1, 11);
    private final RiferimentoTurno pranzo = new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE,
            giorno.atTime(11,30), giorno.atTime(16,0));
    private final RiferimentoTurno cena = new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE,
            giorno.plusDays(2).atTime(18,0), giorno.plusDays(3).atTime(0,30));
    private final RichiestaScambio richiesta = new RichiestaScambio(1, 5, 8, pranzo, cena,
            StatoScambio.APPROVATO, giorno.minusDays(2).atStartOfDay(), null, 42,
            giorno.minusDays(1).atStartOfDay(), null);
    private final List<VoceStoricoScambio> voci = List.of(new VoceStoricoScambio(richiesta, "Anna", "Luca",
            "Titolare", null, VoceStoricoScambio.Incarichi.ALMENO_UNO));
    private final StoricoScambiService service = new StoricoScambiService(new StoricoScambiRepository() {
        @Override public List<VoceStoricoScambio> elenco() { return voci; }
    });

    @Test void accessoSoloTitolare() throws Exception {
        assertThrows(SecurityException.class, () -> service.elenco(null));
        assertThrows(SecurityException.class, () -> service.elenco(
                new Utente(2, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false)));
        assertEquals(voci, service.elenco(new Utente(1, "t", TipoUtente.TITOLARE, null, "Titolare", false)));
    }

    @Test void entrambiIPartecipantiEFiltriCombinati() {
        for (int id : List.of(5, 8)) {
            var f = new FiltroStoricoScambi(id, giorno, giorno, Servizio.PRANZO, StatoScambio.APPROVATO, 42, true);
            assertEquals(voci, service.filtra(voci, f));
        }
        for (var f : List.of(new FiltroStoricoScambi(6,null,null,null,null,null,null),
                new FiltroStoricoScambi(null,null,null,null,null,43,null),
                new FiltroStoricoScambi(null,null,null,null,StatoScambio.RIFIUTATO,null,null),
                new FiltroStoricoScambi(null,null,null,null,null,null,false))) {
            assertTrue(service.filtra(voci, f).isEmpty());
        }
    }

    @Test void dataEServizioDevonoRiguardareLoStessoTurno() {
        for (int distanza : List.of(0, 1, 2, 3)) {
            var data = giorno.plusDays(distanza);
            var f = new FiltroStoricoScambi(null, data, data, Servizio.CENA, null, null, null);
            assertEquals(distanza == 2 ? voci : List.of(), service.filtra(voci, f));
        }
    }

    @Test void nessunFiltroIncludeAncheGliIncarichiSconosciuti() {
        var sconosciute = List.of(new VoceStoricoScambio(richiesta, "A", "B", null, null,
                VoceStoricoScambio.Incarichi.SCONOSCIUTI));
        assertEquals(sconosciute, service.filtra(sconosciute, FiltroStoricoScambi.senzaFiltri()));
        for (boolean capo : List.of(true, false))
            assertTrue(service.filtra(sconosciute, new FiltroStoricoScambi(null,null,null,null,null,null,capo)).isEmpty());
    }
}
