package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.PianoRepository;
import java.sql.SQLException;
import java.time.*;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** US11: anteprima di sola lettura; non approva richieste e non salva nuovi piani. */
public class CoperturaRichiestaService {
    private final PianoRepository piani;
    private final GenerazioneTurniService generatore;

    public CoperturaRichiestaService() {
        this(new PianoRepository(), GenerazioneTurniService.conVincoli());
    }

    public CoperturaRichiestaService(PianoRepository piani, GenerazioneTurniService generatore) {
        this.piani = Objects.requireNonNull(piani);
        this.generatore = Objects.requireNonNull(generatore);
    }

    public enum Stato { COPERTO, NON_COPERTO, DA_VERIFICARE }

    public record Settimana(LocalDate lunedi, Stato stato, boolean pianoSalvato,
                            int turniDaRiassegnare, List<String> dettagli) {
        public Settimana { dettagli = List.copyOf(dettagli); }
    }

    public record Esito(List<Settimana> settimane) {
        public Esito { settimane = List.copyOf(settimane); }
        public Stato stato() {
            // Le verifiche settimanali fissano i piani confinanti: non provano una
            // redistribuzione congiunta di piu' settimane. Evitiamo un verde ingannevole.
            if (settimane.size() != 1 || settimane.stream().anyMatch(s -> s.stato() == Stato.DA_VERIFICARE))
                return Stato.DA_VERIFICARE;
            return settimane.stream().anyMatch(s -> s.stato() == Stato.NON_COPERTO)
                    ? Stato.NON_COPERTO : Stato.COPERTO;
        }
    }

    public Esito verifica(Utente utente, RichiestaAssenza richiesta) throws SQLException {
        if (!Autorizzazioni.consentita(utente, Funzione.VALUTA_RICHIESTE))
            throw new SecurityException("La verifica è riservata al titolare.");
        if (richiesta.stato() != StatoRichiestaAssenza.IN_ATTESA)
            throw new IllegalArgumentException("Seleziona una richiesta in attesa.");
        Assenza ipotesi = new Assenza(richiesta.dipendenteId(), richiesta.inizio(), richiesta.fine(),
                richiesta.tipo(), richiesta.id());
        LocalDate primo = lunedi(richiesta.inizio().toLocalDate());
        LocalDate ultimo = lunedi(richiesta.fine().minusNanos(1).toLocalDate());
        List<Settimana> risultati = new ArrayList<>();
        // Anche la cena della domenica precedente puo' finire dentro un permesso del lunedi'.
        var precedente = piani.trova(primo.minusWeeks(1));
        if (precedente.isPresent() && precedente.get().turni().stream()
                .anyMatch(t -> ipotesi.siSovrappone(t.inizio(), t.fine()))) {
            risultati.add(verificaSettimana(primo.minusWeeks(1), precedente.get(), ipotesi));
        }
        for (LocalDate giorno = primo; !giorno.isAfter(ultimo); giorno = giorno.plusWeeks(1)) {
            risultati.add(verificaSettimana(giorno, piani.trova(giorno).orElse(null), ipotesi));
        }
        return new Esito(risultati);
    }

    private Settimana verificaSettimana(LocalDate lunedi, PianoSettimanale salvato, Assenza ipotesi)
            throws SQLException {
        var esito = generatore.simulaAssenza(lunedi, salvato, piani.trovaConfinanti(lunedi), ipotesi);
        List<String> dettagli = new ArrayList<>();
        Stato stato;
        if (!esito.controlloEseguito() || !esito.violazioni().isEmpty()
                || !esito.problemiCopertura().isEmpty() || esito.piano().turni().isEmpty()) {
            stato = Stato.DA_VERIFICARE;
            dettagli.add("Verifica incompleta: controllare fabbisogni e vincoli del piano.");
            dettagli.addAll(esito.problemiCopertura());
            dettagli.addAll(esito.violazioni());
        } else if (esito.piano().postiScoperti() > 0) {
            stato = Stato.NON_COPERTO;
            dettagli.add("Il fabbisogno minimo non è copribile con l'organico disponibile.");
            esito.piano().turni().stream().filter(t -> t.postiScoperti() > 0).forEach(t -> dettagli.add(
                    t.inizio().toLocalDate() + " · " + t.servizio() + " · " + t.ruolo()
                            + ": " + t.postiScoperti() + " posti scoperti nella simulazione"));
        } else {
            stato = Stato.COPERTO;
            dettagli.add("Il fabbisogno minimo è copribile rispettando i vincoli.");
        }
        int daRiassegnare = salvato == null ? 0 : (int) salvato.assegnazioni().stream()
                .filter(a -> a.dipendenteId() == ipotesi.dipendenteId()
                        && ipotesi.siSovrappone(a.inizio(), a.fine())).count();
        if (daRiassegnare > 0) dettagli.add("Turni del dipendente da riassegnare nel piano salvato: " + daRiassegnare + ".");
        if (salvato == null) {
            dettagli.add("Simulazione provvisoria: piano non salvato, calendario ordinario senza festivi aggiunti. "
                    + "Salva il piano con i festivi previsti e ripeti la verifica.");
            stato = Stato.DA_VERIFICARE;
        }
        dettagli.add("La simulazione può redistribuire i turni della settimana. Nessun piano è stato modificato.");
        return new Settimana(lunedi, stato, salvato != null, daRiassegnare, dettagli);
    }

    private LocalDate lunedi(LocalDate giorno) {
        return giorno.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
