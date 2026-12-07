package it.disagili.turnogiusto.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

/** Bozza settimanale condivisa tra generazione, visualizzazione e verifica. */
public record PianoSettimanale(LocalDate inizioSettimana, List<Turno> turni,
                              List<AssegnazioneCaposala> caposala) {

    /**
     * Mantiene compatibili i chiamanti che creano un piano senza incarichi.
     * Il titolare potrà assegnare i caposala successivamente.
     */
    public PianoSettimanale(LocalDate inizioSettimana, List<Turno> turni) {
        this(inizioSettimana, turni, List.of());
    }

    public PianoSettimanale {
        verificaInizioSettimana(inizioSettimana);
        turni = List.copyOf(turni);
        // Gli incarichi non sono nuove assegnazioni lavorative e non occupano posti.
        // La copia impedisce modifiche dall'esterno dopo la costruzione del piano.
        caposala = List.copyOf(caposala);
        for (Turno turno : turni) {
            LocalDate giorno = turno.inizio().toLocalDate();
            if (giorno.isBefore(inizioSettimana) || !giorno.isBefore(inizioSettimana.plusWeeks(1))) {
                throw new IllegalArgumentException("Il turno deve iniziare nella settimana del piano.");
            }
        }

        // Ogni servizio ha un solo incarico per giorno; pranzo e cena sono distinti.
        for (Servizio servizio : Servizio.values()) {
            Set<LocalDate> giorniAssegnati = new HashSet<>();
            for (AssegnazioneCaposala incarico : caposala) {
                LocalDate giorno = incarico.giorno();
                if (giorno.isBefore(inizioSettimana)
                        || !giorno.isBefore(inizioSettimana.plusWeeks(1))) {
                    throw new IllegalArgumentException(
                            "Il caposala deve riferirsi a un giorno della settimana del piano.");
                }
                if (incarico.servizio() == servizio && !giorniAssegnati.add(giorno)) {
                    throw new IllegalArgumentException(
                            "Può esserci un solo caposala per giorno e servizio.");
                }
            }
        }
        // L'idoneita viene verificata dal service. Conserviamo anche gli incarichi
        // diventati non validi, per poter mostrare al titolare un avviso esplicito.
    }

    /** La pianificazione usa settimane da lunedì a domenica. */
    public static void verificaInizioSettimana(LocalDate data) {
        if (data == null || data.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("Seleziona il lunedì della settimana da pianificare.");
        }
    }

    /** Estrae tutte le assegnazioni dello stato proposto, indipendentemente dalla riga. */
    public List<AssegnazioneTurno> assegnazioni() {
        return turni.stream().flatMap(turno -> turno.assegnazioni().stream()).toList();
    }

    public int postiScoperti() {
        return turni.stream().mapToInt(Turno::postiScoperti).sum();
    }
}
