package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.StoricoScambiRepository;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/** Accesso riservato al titolare. I filtri si applicano all'ultima lettura dello storico. */
public class StoricoScambiService {
    private final StoricoScambiRepository repository;

    public StoricoScambiService() { this(new StoricoScambiRepository()); }

    public StoricoScambiService(StoricoScambiRepository repository) {
        this.repository = Objects.requireNonNull(repository);
    }

    public List<VoceStoricoScambio> elenco(Utente utente) throws SQLException {
        if (utente == null || !utente.isTitolare())
            throw new SecurityException("Lo storico degli scambi è riservato al titolare.");
        return repository.elenco();
    }

    public List<VoceStoricoScambio> filtra(List<VoceStoricoScambio> elenco, FiltroStoricoScambi f) {
        return elenco.stream().filter(v -> {
            var r = v.richiesta();
            if (f.dipendenteId() != null && f.dipendenteId() != r.richiedenteId()
                    && f.dipendenteId() != r.destinatarioId()) return false;
            if (f.stato() != null && r.stato() != f.stato()) return false;
            if (f.responsabileId() != null && !f.responsabileId().equals(r.responsabileId())) return false;
            if (f.coinvolgeCaposala() != null && (v.incarichi() == VoceStoricoScambio.Incarichi.SCONOSCIUTI
                    || f.coinvolgeCaposala() != v.conCaposala())) return false;
            // Giorno e servizio devono corrispondere allo stesso turno.
            return corrisponde(r.turnoRichiedente(), f) || corrisponde(r.turnoDestinatario(), f);
        }).toList();
    }

    private boolean corrisponde(RiferimentoTurno turno, FiltroStoricoScambi f) {
        var giorno = turno.inizio().toLocalDate();
        return (f.dataInizio() == null || !giorno.isBefore(f.dataInizio()))
                && (f.dataFine() == null || !giorno.isAfter(f.dataFine()))
                && (f.servizio() == null || turno.servizio() == f.servizio());
    }
}
