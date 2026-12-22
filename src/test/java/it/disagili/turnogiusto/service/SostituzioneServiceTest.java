package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.SostituzioneRepository.Persona;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.*;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SostituzioneServiceTest {
    private final SostituzioneService service = new SostituzioneService();
    private final LocalDate lunedi = LocalDate.of(2027, 1, 11);
    private final PostoAssegnato posto = posto(1, 0, 18, 390);

    private PostoAssegnato posto(int id, int giorno, int ora, int minuti) {
        var inizio = lunedi.plusDays(giorno).atTime(ora, 0);
        int chiave = id * 100 + giorno;
        return new PostoAssegnato(chiave, chiave, id, "Persona " + id, Ruolo.CAMERIERE,
                ora < 16 ? Servizio.PRANZO : Servizio.CENA, inizio, inizio.plusMinutes(minuti), 2, id == 1, false);
    }

    private Persona persona(int id, int ore) {
        var contratto = new Contratto(id, id, TipoContratto.FULL_TIME, ore, BigDecimal.TEN, lunedi, null);
        return new Persona(new Dipendente(id, "Nome", "Test " + id, Ruolo.CAMERIERE, contratto), false);
    }

    @Test void semprePrimaOrdinarioPoiMenoOreEIdIndipendentementeDallOrdineDiLettura() {
        var posti = List.of(posto, posto(3, 2, 12, 240));
        var persone = List.of(persona(5, 40), persona(3, 40), persona(4, 40), persona(2, 6));
        for (var elenco : List.of(persone, persone.reversed())) {
            var risultato = service.scegli(posto, posti, elenco, List.of()).orElseThrow();
            assertEquals(4, risultato.sostitutoId());
            assertEquals(0, risultato.minutiStraordinario());
        }
    }

    @Test void inEmergenzaPreferisceMenoStraordinarioEChiedeConfermaPrimaDiScrivere() {
        var posti = List.of(posto, posto(2, 2, 12, 240), posto(3, 2, 12, 300));
        var risultato = service.scegli(posto, posti, List.of(persona(2, 8), persona(3, 11)), List.of())
                .orElseThrow();
        assertEquals(3, risultato.sostitutoId());
        assertEquals(30, risultato.minutiStraordinario());
        var titolare = new Utente(1, "t", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(IllegalStateException.class, () -> service.conferma(titolare, risultato, false));
    }

    @Test void escludeUscenteAssenteRuoloDiversoContrattiScadutiOMultipliESovrapposizioni() {
        var assente = new Persona(persona(2, 40).dipendente(), true);
        var cuoco = persona(3, 40);
        cuoco.dipendente().setRuolo(Ruolo.CUOCO);
        var scaduto = persona(4, 40);
        scaduto.dipendente().getContratto().setDataFine(lunedi.minusDays(1));
        var persone = List.of(persona(1, 40), assente, cuoco, scaduto, persona(5, 40), persona(6, 40), persona(6, 20));
        assertTrue(service.scegli(posto, List.of(posto, posto(5, 0, 18, 390)), persone, List.of()).isEmpty());
    }

    @Test void emergenzaNonDerogaARiposoConfinanteDoppioServizioOGiornoLibero() {
        var persona = List.of(persona(2, 4));
        for (var vicino : List.of(posto(2, -1, 22, 570), posto(2, 1, 10, 180), posto(2, 0, 11, 240))) {
            assertTrue(service.scegli(posto, List.of(posto, vicino), persona, List.of()).isEmpty());
        }
        List<PostoAssegnato> setteGiorni = new ArrayList<>(List.of(posto));
        for (int giorno = 1; giorno < 7; giorno++) setteGiorni.add(posto(2, giorno, 18, 300));
        assertTrue(service.scegli(posto, setteGiorni, persona, List.of()).isEmpty());
        // Il turno confinante finisce alle 07, esattamente 11 ore prima. Non aumenta il monte ore.
        var valido = service.scegli(posto, List.of(posto, posto(2, -1, 22, 540)), persona, List.of()).orElseThrow();
        assertEquals(0, valido.minutiPrima());
    }

    @Test void cenaDellaDomenicaRispettaAncheIlRiposoPrimaDelLunediSuccessivo() {
        var domenica = posto(1, 6, 18, 390);
        var mattina = posto(2, 7, 11, 240);
        assertTrue(service.scegli(domenica, List.of(domenica, mattina), List.of(persona(2, 40)),
                List.of()).isEmpty());
    }

    @Test void partTimeRichiedeCoperturaCompletaAncheOltreMezzanotteEQuotaDiSala() {
        var partTime = persona(2, 20);
        partTime.dipendente().getContratto().setTipoContratto(TipoContratto.PART_TIME);
        var prima = new Disponibilita(2, DayOfWeek.MONDAY, LocalTime.of(18, 0), LocalTime.MIDNIGHT);
        var seconda = new Disponibilita(2, DayOfWeek.TUESDAY, LocalTime.MIDNIGHT, LocalTime.of(0, 30));
        assertTrue(service.scegli(posto, List.of(posto), List.of(partTime), List.of(prima)).isEmpty());
        var fasce = List.of(prima, seconda);
        assertTrue(service.scegli(posto, List.of(posto), List.of(partTime), fasce).isPresent());
        var collega = persona(3, 20);
        collega.dipendente().getContratto().setTipoContratto(TipoContratto.PART_TIME);
        var occupato = new PostoAssegnato(2, posto.turnoId(), 3, "Collega", posto.ruolo(), posto.servizio(),
                posto.inizio(), posto.fine(), 2, false, false);
        assertTrue(service.scegli(posto, List.of(posto, occupato), List.of(partTime, collega), fasce).isEmpty());
    }

    @Test void dipendenteENessunaSessioneSonoBloccatiAncheSenzaInterfaccia() {
        Utente dipendente = new Utente(2, "d", TipoUtente.DIPENDENTE, 1, "Dipendente", false);
        for (Utente u : new Utente[]{null, dipendente}) {
            assertThrows(SecurityException.class, () -> service.elenco(u, lunedi));
            assertThrows(SecurityException.class, () -> service.cerca(u, posto));
            assertThrows(SecurityException.class, () -> service.conferma(u,
                    new PropostaSostituzione(posto, 2, "Test", 0, 2400), true));
        }
    }
}
