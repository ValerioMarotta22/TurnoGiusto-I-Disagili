package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.repository.PianoRepository;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * La pagina del dipendente: i SUOI turni di una settimana, letti dal piano salvato dal titolare.
 * Il dipendente vede solo se stesso: l'ID gli arriva dal chiamante (la sessione), non da una scelta libera.
 */
public class MieiTurniService {
    /** Solo dati di lettura: nessun contratto o dato sulle assenze viene esposto alla schermata. */
    public record CaposalaServizio(LocalDate giorno, it.disagili.turnogiusto.model.Servizio servizio,
                                   int dipendenteId, String nome, boolean presente) { }

    /**
     * pianoPresente = esiste un piano salvato per quella settimana (se no, il titolare non l'ha ancora fatto);
     * turni         = le righe del piano in cui il dipendente e' assegnato;
     * durata        = le ore totali di quei turni.
     */
    public record Settimana(boolean pianoPresente, List<Turno> turni, Duration durata,
                            List<CaposalaServizio> caposala) {
        // Compatibilita con i chiamanti che non hanno ancora incarichi da mostrare.
        public Settimana(boolean pianoPresente, List<Turno> turni, Duration durata) {
            this(pianoPresente, turni, durata, List.of());
        }
        public Settimana {
            turni = List.copyOf(turni);
            caposala = List.copyOf(caposala);
        }
    }

    private final PianoRepository piani;
    private final it.disagili.turnogiusto.repository.DipendenteRepository dipendenti;

    public MieiTurniService() {
        this(new PianoRepository());
    }

    // Per i test: permette di passare un repository finto.
    MieiTurniService(PianoRepository piani) {
        this(piani, new it.disagili.turnogiusto.repository.DipendenteRepository());
    }

    MieiTurniService(PianoRepository piani, it.disagili.turnogiusto.repository.DipendenteRepository dipendenti) {
        this.piani = Objects.requireNonNull(piani);
        this.dipendenti = Objects.requireNonNull(dipendenti);
    }

    public Settimana turniDi(int dipendenteId, LocalDate lunedi) throws SQLException {
        Optional<PianoSettimanale> piano = piani.trova(lunedi);
        if (piano.isEmpty()) {
            return new Settimana(false, List.of(), Duration.ZERO);
        }
        // Tengo solo le righe in cui questa persona e' tra gli assegnati.
        List<Turno> miei = piano.get().turni().stream()
                .filter(turno -> turno.assegnazioni().stream().anyMatch(a -> a.dipendenteId() == dipendenteId))
                .toList();
        Duration durata = Duration.ZERO;
        for (Turno turno : miei) {
            for (AssegnazioneTurno assegnazione : turno.assegnazioni()) {
                if (assegnazione.dipendenteId() == dipendenteId) {
                    durata = durata.plus(Duration.between(assegnazione.inizio(), assegnazione.fine()));
                }
            }
        }
        // L'incarico riguarda il servizio intero: anche un cuoco deve vedere il caposala.
        // Esponiamo soltanto gli incarichi dei servizi nei quali lavora il richiedente.
        var incarichi = new java.util.ArrayList<CaposalaServizio>();
        for (var incarico : piano.get().caposala()) {
            // Le proposte sono riservate alla revisione del titolare.
            // Al dipendente mostriamo solo incarichi confermati; altrimenti
            // la schermata mantiene "Da assegnare", senza nominare il candidato.
            if (!incarico.confermato()) continue;
            if (miei.stream().noneMatch(t -> t.inizio().toLocalDate().equals(incarico.giorno())
                    && t.servizio() == incarico.servizio())) continue;
            String nome = dipendenti.trovaTutti(incarico.giorno()).stream()
                    .filter(d -> d.getId() == incarico.dipendenteId())
                    .map(d -> d.getNomeCompleto()).findFirst()
                    .orElse("Dipendente " + incarico.dipendenteId());
            boolean presente = piano.get().turni().stream()
                    .filter(t -> t.inizio().toLocalDate().equals(incarico.giorno())
                            && t.servizio() == incarico.servizio())
                    .flatMap(t -> t.assegnazioni().stream())
                    .anyMatch(a -> a.dipendenteId() == incarico.dipendenteId());
            incarichi.add(new CaposalaServizio(incarico.giorno(), incarico.servizio(),
                    incarico.dipendenteId(), nome, presente));
        }
        return new Settimana(true, miei, durata, incarichi);
    }
}
