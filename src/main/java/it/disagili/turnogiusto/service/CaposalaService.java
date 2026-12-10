package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.model.Dipendente;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Ruolo;
import it.disagili.turnogiusto.model.Servizio;
import java.util.List;
import java.time.LocalDate;
import java.util.Objects;
import it.disagili.turnogiusto.model.AssegnazioneCaposala;
import java.util.ArrayList;
import java.util.Optional;
import java.util.Map;
import java.util.Comparator;
import java.util.stream.Collectors;

/**
 * Gestisce le regole per l'incarico di caposala.
 * La scelta non aggiunge una nuova assegnazione lavorativa.
 */
public class CaposalaService {
    /** Conferma atomica in memoria: se un servizio ha problemi, nessun incarico cambia. */
    public PianoSettimanale confermaTutti(PianoSettimanale piano,
                                         Map<LocalDate, List<Dipendente>> dati) {
        return confermaTutti(piano, dati, List.of());
    }

    /** Come sopra, ma un caposala in ferie, permesso o malattia blocca la conferma. */
    public PianoSettimanale confermaTutti(PianoSettimanale piano,
                                         Map<LocalDate, List<Dipendente>> dati,
                                         List<Assenza> assenze) {
        Objects.requireNonNull(assenze);
        Objects.requireNonNull(piano);
        Objects.requireNonNull(dati);
        var problemi = new ArrayList<String>();
        var controllati = new java.util.HashSet<String>();
        for (var turno : piano.turni()) {
            var giorno = turno.inizio().toLocalDate();
            var servizio = turno.servizio();
            String chiave = giorno + " - " + servizio;
            if (!controllati.add(chiave)) continue;
            var incarico = piano.caposala().stream().filter(a -> a.giorno().equals(giorno)
                    && a.servizio() == servizio).findFirst();
            if (incarico.isEmpty()) {
                problemi.add(chiave + ": caposala da assegnare");
                continue;
            }
            var persone = dati.get(giorno);
            var persona = persone == null ? null : persone.stream()
                    .filter(Objects::nonNull).filter(d -> d.getId() == incarico.get().dipendenteId())
                    .findFirst().orElse(null);
            if (!haRequisitiNelServizio(piano, giorno, servizio, persona)) {
                problemi.add(chiave + ": caposala non idoneo o dati non disponibili");
            } else if (assente(piano, giorno, servizio, persona.getId(), assenze)) {
                problemi.add(chiave + ": caposala assente, scegline un altro");
            }
        }
        // Anche un incarico rimasto senza righe di servizio non va confermato.
        for (var incarico : piano.caposala()) {
            if (!controllati.contains(incarico.giorno() + " - " + incarico.servizio())) {
                problemi.add(incarico.giorno() + " - " + incarico.servizio() + ": servizio non presente");
            }
        }
        if (!problemi.isEmpty()) throw new IllegalArgumentException(String.join("\n", problemi));
        return new PianoSettimanale(piano.inizioSettimana(), piano.turni(), piano.caposala().stream()
                .map(a -> new AssegnazioneCaposala(a.giorno(), a.servizio(), a.dipendenteId(), true)).toList());
    }

    /**
     * Propone un caposala per ogni giorno e servizio presenti nel piano.
     *
     * Usa i dipendenti con il contratto relativo a ciascun giorno.
     * Conserva gli incarichi esistenti, anche se richiedono una verifica.
     * Non modifica turni, ore o numero di persone assegnate.
     *
     * Le assenze non servono qui: la generazione non assegna ai turni chi è assente.
     */
    public PianoSettimanale proponi(
            PianoSettimanale piano,
            Map<LocalDate, List<Dipendente>> dipendentiPerGiorno
    ) {
        Objects.requireNonNull(piano, "Il piano è obbligatorio.");
        Objects.requireNonNull(
                dipendentiPerGiorno,
                "I dipendenti per giorno sono obbligatori."
        );

        var incarichi = new ArrayList<>(piano.caposala());

        for (var turno : piano.turni()) {
            LocalDate giorno = turno.inizio().toLocalDate();
            Servizio servizio = turno.servizio();

            // Lo stesso servizio contiene più righe, una per ruolo.
            // Basta un solo incarico per quel giorno e servizio.
            boolean giaPresente = incarichi.stream().anyMatch(incarico ->
                    incarico.giorno().equals(giorno)
                            && incarico.servizio() == servizio
            );

            if (giaPresente) {
                continue;
            }

            // Una lista vuota significa nessun dipendente disponibile nei dati.
            // Una data mancante significa invece che i dati non sono stati forniti.
            List<Dipendente> dipendenti = dipendentiPerGiorno.get(giorno);
            if (dipendenti == null) {
                throw new IllegalArgumentException(
                        "Mancano i dati dei dipendenti per il giorno " + giorno
                );
            }

            var candidato = candidati(piano, giorno, servizio, dipendenti)
                    .stream()
                    .min(Comparator.comparingInt(Dipendente::getId));

            // Nessun candidato: lasciamo il servizio senza incarico.
            // Il controllo degli avvisi potrà segnalare che manca il caposala.
            if (candidato.isPresent()) {
                incarichi.add(new AssegnazioneCaposala(
                        giorno,
                        servizio,
                        candidato.get().getId(),
                        false
                ));
            }
        }

        return new PianoSettimanale(
                piano.inizioSettimana(),
                piano.turni(),
                incarichi
        );
    }





    /**
     * Unisce i requisiti contrattuali alla presenza effettiva nel servizio scelto.
     * Non aggiunge turni e non modifica il piano. Le assenze si controllano a parte
     * con {@link #assente}.
     * Il contratto del dipendente deve essere quello relativo al giorno richiesto.
     */
    public boolean haRequisitiNelServizio(PianoSettimanale piano, LocalDate giorno,
                                         Servizio servizio, Dipendente dipendente) {
        Objects.requireNonNull(piano, "Il piano è obbligatorio.");
        Objects.requireNonNull(giorno, "Il giorno del servizio è obbligatorio.");
        Objects.requireNonNull(servizio, "Il servizio è obbligatorio.");

        if (!haRequisitiContrattuali(dipendente, giorno)) {
            return false;
        }

        // Una cena appartiene al giorno in cui inizia, anche se finisce dopo
        // mezzanotte. Cerchiamo nella riga dei camerieri di quel preciso servizio.
        return piano.turni().stream()
                .filter(turno -> turno.inizio().toLocalDate().equals(giorno))
                .filter(turno -> turno.servizio() == servizio)
                .filter(turno -> turno.ruolo() == Ruolo.CAMERIERE)
                .flatMap(turno -> turno.assegnazioni().stream())
                // Confrontiamo gli ID: due oggetti Java possono indicare la stessa persona.
                .anyMatch(assegnazione -> assegnazione.dipendenteId() == dipendente.getId());
    }

    /**
     * Restituisce i candidati che rispettano ruolo, contratto
     * e presenza nel servizio selezionato.
     *
     * I dipendenti devono essere forniti con il contratto relativo
     * al giorno del servizio. Per escludere chi è assente si usa la
     * versione che riceve anche le assenze.
     *
     * Non assegna automaticamente il caposala e non modifica il piano.
     */
    public List<Dipendente> candidati(
            PianoSettimanale piano,
            LocalDate giorno,
            Servizio servizio,
            List<Dipendente> dipendenti
    ) {
        Objects.requireNonNull(piano, "Il piano è obbligatorio.");
        Objects.requireNonNull(giorno, "Il giorno del servizio è obbligatorio.");
        Objects.requireNonNull(servizio, "Il servizio è obbligatorio.");
        Objects.requireNonNull(dipendenti, "L'elenco dei dipendenti è obbligatorio.");

        return dipendenti.stream()
                .filter(dipendente ->
                        haRequisitiNelServizio(piano, giorno, servizio, dipendente))
                .distinct()
                .toList();
    }

    /** Candidati che, in più, non sono in ferie, permesso o malattia durante quel servizio. */
    public List<Dipendente> candidati(PianoSettimanale piano, LocalDate giorno, Servizio servizio,
                                     List<Dipendente> dipendenti, List<Assenza> assenze) {
        Objects.requireNonNull(assenze, "Le assenze sono obbligatorie.");
        return candidati(piano, giorno, servizio, dipendenti).stream()
                .filter(d -> !assente(piano, giorno, servizio, d.getId(), assenze))
                .toList();
    }

    /** Vero se un'assenza del dipendente si sovrappone all'orario dei camerieri di quel servizio. */
    public boolean assente(PianoSettimanale piano, LocalDate giorno, Servizio servizio,
                           int dipendenteId, List<Assenza> assenze) {
        return piano.turni().stream()
                .filter(turno -> turno.inizio().toLocalDate().equals(giorno)
                        && turno.servizio() == servizio && turno.ruolo() == Ruolo.CAMERIERE)
                .anyMatch(turno -> assenze.stream().anyMatch(a -> a.dipendenteId() == dipendenteId
                        && a.siSovrappone(turno.inizio(), turno.fine())));
    }

    /**
     * US22: segnala che a un servizio manca il caposala perché la persona incaricata è assente,
     * non è più nel turno o non ha più i requisiti, e propone chi può sostituirla.
     * Vuoto se il servizio non ha un incarico oppure l'incaricato è regolarmente presente.
     */
    public Optional<String> caposalaMancante(PianoSettimanale piano, LocalDate giorno, Servizio servizio,
                                             List<Dipendente> dipendenti, List<Assenza> assenze) {
        var incarico = piano.caposala().stream()
                .filter(a -> a.giorno().equals(giorno) && a.servizio() == servizio)
                .findFirst();
        if (incarico.isEmpty()) {
            return Optional.empty();
        }
        int id = incarico.get().dipendenteId();
        var persona = dipendenti.stream().filter(Objects::nonNull)
                .filter(d -> d.getId() == id).findFirst().orElse(null);
        String problema;
        if (assente(piano, giorno, servizio, id, assenze)) {
            problema = " è assente";
        } else if (!haRequisitiNelServizio(piano, giorno, servizio, persona)) {
            problema = " non è più nel turno o non ha i requisiti";
        } else {
            return Optional.empty();
        }
        String nome = persona == null ? "il dipendente incaricato" : persona.getNomeCompleto();
        String sostituti = candidati(piano, giorno, servizio, dipendenti, assenze).stream()
                .map(Dipendente::getNomeCompleto)
                .collect(Collectors.joining(", "));
        return Optional.of("manca il caposala: " + nome + problema + ". " + (sostituti.isEmpty()
                ? "Nessun cameriere full-time del turno può sostituirlo."
                : "Possono sostituirlo: " + sostituti + "."));
    }

    /** Come {@link #assegna}, ma rifiuta una persona assente in quel servizio. */
    public PianoSettimanale assegna(PianoSettimanale piano, LocalDate giorno, Servizio servizio,
                                    Dipendente dipendente, List<Assenza> assenze) {
        Objects.requireNonNull(assenze, "Le assenze sono obbligatorie.");
        if (dipendente != null && assente(piano, giorno, servizio, dipendente.getId(), assenze)) {
            throw new IllegalArgumentException(
                    dipendente.getNomeCompleto() + " è assente durante questo servizio: scegli un'altra persona.");
        }
        return assegna(piano, giorno, servizio, dipendente);
    }

    /**
     * Applica la scelta del caposala alla bozza, senza salvare sul database.
     *
     * Conserva i turni e gli incarichi degli altri servizi.
     * Il piano ricevuto resta invariato: viene restituito un nuovo piano.
     *
     * L'autorizzazione del titolare è controllata dalla schermata.
     */
    public PianoSettimanale assegna(
            PianoSettimanale piano,
            LocalDate giorno,
            Servizio servizio,
            Dipendente dipendente
    ) {
        // Riutilizziamo gli stessi controlli dell'elenco candidati:
        // non basta che una persona fosse selezionabile in precedenza.
        if (!haRequisitiNelServizio(piano, giorno, servizio, dipendente)) {
            throw new IllegalArgumentException(
                    "Scegli un cameriere full-time con contratto valido "
                            + "e già assegnato al servizio."
            );
        }

        // Copiamo gli incarichi perché la lista del piano è immutabile.
        var incarichi = new ArrayList<>(piano.caposala());

        // Eliminiamo soltanto la scelta precedente per questo servizio.
        // Gli incarichi degli altri giorni o dell'altro servizio restano.
        incarichi.removeIf(incarico ->
                incarico.giorno().equals(giorno)
                        && incarico.servizio() == servizio
        );

        incarichi.add(new AssegnazioneCaposala(
                giorno,
                servizio,
                dipendente.getId()
        ));

        // Le assegnazioni lavorative non cambiano: nessun posto aggiuntivo.
        return new PianoSettimanale(
                piano.inizioSettimana(),
                piano.turni(),
                incarichi
        );
    }

    /**
     * Segnala un incarico mancante o non più valido nel servizio selezionato.
     * Conserva la scelta salvata, così il titolare può vedere chi era incaricato.
     *
     * I dipendenti devono avere il contratto relativo al giorno del servizio.
     * Le assenze sono segnalate da {@link #caposalaMancante}.
     */
    public Optional<String> avviso(
            PianoSettimanale piano,
            LocalDate giorno,
            Servizio servizio,
            List<Dipendente> dipendenti
    ) {
        Objects.requireNonNull(piano, "Il piano è obbligatorio.");
        Objects.requireNonNull(giorno, "Il giorno del servizio è obbligatorio.");
        Objects.requireNonNull(servizio, "Il servizio è obbligatorio.");
        Objects.requireNonNull(dipendenti, "L'elenco dei dipendenti è obbligatorio.");

        // Cerchiamo l'incarico di questo giorno e servizio, non degli altri.
        var incarico = piano.caposala().stream()
                .filter(scelta -> scelta.giorno().equals(giorno)
                        && scelta.servizio() == servizio)
                .findFirst();

        if (incarico.isEmpty()) {
            return Optional.of("Caposala da assegnare.");
        }

        int dipendenteId = incarico.get().dipendenteId();

        // Prima controlliamo la presenza: se la persona è stata rimossa,
        // il titolare deve scegliere nuovamente il responsabile del servizio.
        boolean presente = piano.turni().stream()
                .filter(turno -> turno.inizio().toLocalDate().equals(giorno)
                        && turno.servizio() == servizio)
                .flatMap(turno -> turno.assegnazioni().stream())
                .anyMatch(assegnazione ->
                        assegnazione.dipendenteId() == dipendenteId);

        if (!presente) {
            return Optional.of(
                    "Caposala da riassegnare: il dipendente incaricato "
                            + "non è più presente nel servizio."
            );
        }

        var dipendente = dipendenti.stream()
                .filter(Objects::nonNull)
                .filter(persona -> persona.getId() == dipendenteId)
                .findFirst();

        if (dipendente.isEmpty()) {
            return Optional.of(
                    "Impossibile verificare il caposala: "
                            + "dati del dipendente non disponibili."
            );
        }

        if (!haRequisitiNelServizio(
                piano, giorno, servizio, dipendente.get())) {
            return Optional.of(
                    "Il caposala assegnato non è più idoneo: "
                            + "verifica ruolo, contratto e assegnazione come cameriere."
            );
        }

        // Una proposta valida non e ancora una decisione del titolare.
        // I problemi di presenza o contratto hanno precedenza su questo promemoria.
        if (!incarico.get().confermato()) {
            return Optional.of("Caposala proposto: in attesa di conferma del titolare.");
        }
        return Optional.empty();
    }

    /**
     * Verifica soltanto i requisiti di ruolo e contratto.
     * La presenza nel servizio e l'assenza di impedimenti devono essere
     * controllate separatamente prima della scelta.
     *
     * Il chiamante deve fornire il dipendente con il contratto relativo
     * al giorno del servizio, non necessariamente quello di oggi.
     */
    public boolean haRequisitiContrattuali(Dipendente dipendente, LocalDate giorno) {
        Objects.requireNonNull(giorno, "Il giorno del servizio è obbligatorio.");

        // Le condizioni sono valutate in ordine: senza dipendente o contratto
        // ci fermiamo prima di accedere ai dati mancanti.
        return dipendente != null
                && dipendente.getId() > 0
                && dipendente.puoEssereCaposala()
                && dipendente.getContratto().isValidoIl(giorno);
    }
}
