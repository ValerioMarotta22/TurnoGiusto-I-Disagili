package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;
import it.disagili.turnogiusto.support.AssenzeInMemoria;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Legge i dati locali e simula SOLO in memoria: non salva piani, richieste o assenze sul database. */
@Tag("database")
class NataleSimulazioneDatabaseTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 12, 21);
    private static final Set<LocalDate> FESTIVI = Set.of(LUNEDI.plusDays(3), LUNEDI.plusDays(4));

    @Test void feriePermessiESostituzioniRispettanoRuoliFabbisogniEOrariNellaSettimanaNatalizia() throws Exception {
        List<Fabbisogno> fabbisogni = new FabbisognoRepository().trovaTutti();
        var anagrafiche = new DipendenteRepository();
        Map<LocalDate, List<Dipendente>> perGiorno = new HashMap<>();
        var confinanti = new PianoRepository().trovaConfinanti(LUNEDI);
        Set<LocalDate> giorni = new HashSet<>(LUNEDI.datesUntil(LUNEDI.plusDays(8)).toList());
        for (var c : confinanti) c.inizio().toLocalDate().datesUntil(c.fine().toLocalDate().plusDays(1)).forEach(giorni::add);
        for (LocalDate giorno : giorni) perGiorno.put(giorno, anagrafiche.trovaTutti(giorno));
        Map<Integer, Dipendente> persone = new HashMap<>();
        perGiorno.values().forEach(lista -> lista.forEach(d -> persone.put(d.getId(), d)));
        Map<Integer, List<Disponibilita>> finestre = new HashMap<>();
        for (int id : persone.keySet()) finestre.put(id, new DisponibilitaRepository().trovaPerDipendente(id));
        List<Assenza> esistenti = new AssenzaService().trovaNelPeriodo(LUNEDI.atStartOfDay(), LUNEDI.plusDays(8).atStartOfDay());
        var letturaPersone = new DipendenteRepository() {
            @Override public List<Dipendente> trovaTutti(LocalDate data) { return perGiorno.getOrDefault(data, List.of()); }
        };
        var letturaFabbisogni = new FabbisognoRepository() {
            @Override public List<Fabbisogno> trovaTutti() { return fabbisogni; }
        };
        var letturaFinestre = new DisponibilitaRepository() {
            @Override public List<Disponibilita> trovaPerDipendente(int id) { return finestre.getOrDefault(id, List.of()); }
        };
        var scenari = new LinkedHashMap<String, List<Assenza>>();
        scenari.put("Situazione iniziale", List.of());
        List<Assenza> permessi = new ArrayList<>();
        List<Assenza> ferieSettimana = new ArrayList<>();
        // Una persona full-time per ruolo, selezionata dai dati attualmente presenti.
        for (Ruolo ruolo : Ruolo.values()) {
            Dipendente persona = perGiorno.get(LUNEDI).stream().filter(d -> d.getRuolo() == ruolo
                    && d.getContratto() != null && !d.isPartTime()).min(Comparator.comparingInt(Dipendente::getId)).orElseThrow();
            int id = persona.getId();
            scenari.put("Ferie giovedi/venerdi: " + ruolo, List.of(new Assenza(id,
                    LUNEDI.plusDays(3).atStartOfDay(), LUNEDI.plusDays(5).atStartOfDay(), TipoAssenza.FERIE, id)));
            permessi.add(new Assenza(id, LUNEDI.plusDays(3).atTime(23, 45),
                    LUNEDI.plusDays(4).atTime(0, 15), TipoAssenza.PERMESSO, id));
            ferieSettimana.add(new Assenza(id, LUNEDI.atStartOfDay(), LUNEDI.plusWeeks(1).atStartOfDay(), TipoAssenza.FERIE, id));
        }
        scenari.put("Permesso notturno: una persona per ruolo", permessi);
        scenari.put("Ferie intera settimana: una persona per ruolo", ferieSettimana);
        List<String> rapporto = new ArrayList<>();
        rapporto.add("Simulazione in memoria, dati locali; settimana 21-27 dicembre 2026.");
        rapporto.add("Lun-mar-mer FERIALE; gio-ven FESTIVO; sab-dom WEEKEND. Nessuna scrittura sul database.");
        rapporto.add("Scoperture per ruolo (una scopertura e un posto/servizio non coperto):");
        PianoSettimanale base = null;
        for (var scenario : scenari.entrySet()) {
            List<Assenza> periodi = new ArrayList<>(esistenti);
            periodi.addAll(scenario.getValue());
            var assenze = AssenzeInMemoria.service(periodi.toArray(Assenza[]::new));
            var generatore = new GenerazioneTurniService(letturaFabbisogni, letturaPersone, letturaFinestre,
                    new VerificatoreVincoliUS07(), assenze);
            var esito = generatore.generaPerRuolo(LUNEDI, FESTIVI, confinanti);
            var piano = esito.piano();
            assertTrue(esito.violazioni().isEmpty(), scenario.getKey() + ": " + esito.violazioni());
            verificaStruttura(piano, fabbisogni, persone, periodi);
            if (base == null) base = piano;
            assertEquals(base.turni().size(), piano.turni().size());
            for (int i = 0; i < base.turni().size(); i++) {
                Turno prima = base.turni().get(i), dopo = piano.turni().get(i);
                assertEquals(prima.ruolo(), dopo.ruolo());
                assertEquals(prima.inizio(), dopo.inizio());
                assertEquals(prima.fine(), dopo.fine());
                assertEquals(prima.postiRichiesti(), dopo.postiRichiesti());
            }
            StringBuilder riga = new StringBuilder(scenario.getKey());
            for (Ruolo ruolo : Ruolo.values()) {
                int scoperti = piano.turni().stream().filter(t -> t.ruolo() == ruolo).mapToInt(Turno::postiScoperti).sum();
                riga.append(" | ").append(ruolo).append(": ").append(scoperti);
            }
            rapporto.add(riga.toString());
            assertTrue(esito.problemiCopertura().isEmpty());
            Set<Ruolo> scoperti = EnumSet.noneOf(Ruolo.class);
            for (Turno turno : piano.turni()) if (turno.postiScoperti() > 0) scoperti.add(turno.ruolo());
            assertEquals(scoperti, new HashSet<>(esito.assunzioni().stream().map(SuggerimentoAssunzione::ruolo).toList()));
            for (var assunzione : esito.assunzioni()) rapporto.add("  " + assunzione.descrizione());

            var modifica = new ModificaPianoService(new PianoRepository() {
                @Override public List<AssegnazioneTurno> trovaConfinanti(LocalDate data) { return confinanti; }
                @Override public void salva(PianoSettimanale p) { fail("La simulazione non salva sul database"); }
            }, letturaPersone, generatore::verificaProposta, generatore, assenze);
            Set<Ruolo> sostituiti = EnumSet.noneOf(Ruolo.class);
            for (Turno turno : piano.turni()) {
                for (Dipendente candidato : modifica.candidati(piano, turno)) {
                    assertEquals(turno.ruolo(), candidato.getRuolo());
                    assertTrue(periodi.stream().noneMatch(a -> a.dipendenteId() == candidato.getId()
                            && a.siSovrappone(turno.inizio(), turno.fine())));
                    if (turno.assegnazioni().isEmpty() || sostituiti.contains(turno.ruolo())) continue;
                    var risultato = modifica.sostituisci(piano, turno,
                            turno.assegnazioni().getFirst().dipendenteId(), candidato.getId()).piano();
                    verificaStruttura(risultato, fabbisogni, persone, periodi);
                    for (int i = 0; i < piano.turni().size(); i++) {
                        if (!piano.turni().get(i).equals(turno)) assertEquals(piano.turni().get(i), risultato.turni().get(i));
                    }
                    sostituiti.add(turno.ruolo());
                }
            }
            // Con ferie estese un ruolo puo non avere sostituti: e una scopertura, non un motivo per cambiare ruolo.
            rapporto.add("  Sostituzioni simulate dove esistono candidati: " + sostituiti);
        }
        rapporto.add("Esito: zero scambi di ruolo; invariati orari/fabbisogni; nessuna assegnazione durante un'assenza.");
        rapporto.add("Ogni sostituzione modifica una sola riga. I vincoli US07 del piano generato risultano rispettati.");
        Files.write(Path.of("target", "simulazione-natale.txt"), rapporto);
    }

    private void verificaStruttura(PianoSettimanale piano, List<Fabbisogno> fabbisogni,
                                   Map<Integer, Dipendente> persone, List<Assenza> assenze) {
        for (LocalDate giorno : LUNEDI.datesUntil(LUNEDI.plusWeeks(1)).toList()) {
            TipoGiorno tipo = FESTIVI.contains(giorno) ? TipoGiorno.FESTIVO
                    : giorno.getDayOfWeek().getValue() >= 6 ? TipoGiorno.WEEKEND : TipoGiorno.FERIALE;
            for (Fabbisogno f : fabbisogni) {
                if (f.getTipoGiorno() != tipo) continue;
                var righe = piano.turni().stream().filter(t -> t.inizio().toLocalDate().equals(giorno)
                        && t.ruolo() == f.getRuolo() && t.servizio() == f.getServizio()).toList();
                assertEquals(f.getNumeroMinimoDipendenti() == 0 ? 0 : 1, righe.size());
                if (!righe.isEmpty()) assertEquals(f.getNumeroMinimoDipendenti(), righe.getFirst().postiRichiesti());
            }
        }
        for (Turno turno : piano.turni()) {
            var orario = OrariTurni.per(turno.ruolo(), turno.servizio());
            assertEquals(orario.inizio(), turno.inizio().toLocalTime());
            assertEquals(orario.fineDelServizio(turno.inizio().toLocalDate()), turno.fine());
            Set<Integer> assegnati = new HashSet<>();
            for (var a : turno.assegnazioni()) {
                assertTrue(assegnati.add(a.dipendenteId()), "Nessun assegnato duplicato");
                assertEquals(turno.ruolo(), persone.get(a.dipendenteId()).getRuolo());
                assertTrue(assenze.stream().noneMatch(x -> x.dipendenteId() == a.dipendenteId()
                        && x.siSovrappone(a.inizio(), a.fine())));
            }
        }
    }
}
