package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import java.sql.*;
import java.util.List;
import java.util.Objects;

/** US11: esito e assenza devono essere entrambi salvati, oppure nessuno dei due. */
public class ValutazioneRichiesteService {
    private final FornitoreConnessioni connessioni;
    private final ValutazioneRichiesteRepository richieste;
    private final AssenzaService assenze;

    public ValutazioneRichiesteService() { this(Database::getConnection); }

    public ValutazioneRichiesteService(FornitoreConnessioni connessioni) {
        this(connessioni, new ValutazioneRichiesteRepository(connessioni),
                new AssenzaService(new AssenzaRepository(connessioni)));
    }

    public ValutazioneRichiesteService(FornitoreConnessioni connessioni,
                                       ValutazioneRichiesteRepository richieste, AssenzaService assenze) {
        this.connessioni = Objects.requireNonNull(connessioni);
        this.richieste = Objects.requireNonNull(richieste);
        this.assenze = Objects.requireNonNull(assenze);
    }

    public List<RichiestaAssenza> richieste(Utente utente) throws SQLException {
        richiediTitolare(utente);
        return richieste.trovaTutte();
    }

    public void valuta(Utente utente, int richiestaId, StatoRichiestaAssenza esito, String nota) throws SQLException {
        valuta(utente, richiestaId, esito, nota, null);
    }

    /** Evita di approvare date diverse da quelle appena mostrate e simulate. */
    public void valuta(Utente utente, RichiestaAssenza visualizzata, StatoRichiestaAssenza esito, String nota)
            throws SQLException {
        Objects.requireNonNull(visualizzata);
        valuta(utente, visualizzata.id(), esito, nota, visualizzata);
    }

    private void valuta(Utente utente, int richiestaId, StatoRichiestaAssenza esito, String nota,
                        RichiestaAssenza visualizzata) throws SQLException {
        richiediTitolare(utente);
        if (richiestaId <= 0) throw new IllegalArgumentException("Seleziona una richiesta.");
        if (esito != StatoRichiestaAssenza.APPROVATA && esito != StatoRichiestaAssenza.RIFIUTATA) {
            throw new IllegalArgumentException("Scegli approvazione o rifiuto.");
        }
        String motivazione = nota == null ? "" : nota.trim();
        if (motivazione.length() > 1000) throw new IllegalArgumentException("La nota supera i 1000 caratteri.");

        try (Connection c = connessioni.apri()) {
            c.setAutoCommit(false);
            try {
                RichiestaAssenza richiesta = richieste.bloccaPerId(c, richiestaId)
                        .orElseThrow(() -> new IllegalArgumentException("Richiesta non trovata."));
                if (richiesta.stato() != StatoRichiestaAssenza.IN_ATTESA) {
                    throw new IllegalStateException("La richiesta è già stata valutata. Aggiorna l'elenco.");
                }
                if (visualizzata != null && (!richiesta.inizio().equals(visualizzata.inizio())
                        || !richiesta.fine().equals(visualizzata.fine()) || richiesta.tipo() != visualizzata.tipo()
                        || richiesta.dipendenteId() != visualizzata.dipendenteId()
                        || !richiesta.motivo().equals(visualizzata.motivo()))) {
                    throw new IllegalStateException("La richiesta è stata modificata. Aggiorna l'elenco e verifica le nuove date.");
                }
                richieste.aggiornaEsito(c, richiestaId, esito, motivazione, utente.id());
                if (esito == StatoRichiestaAssenza.APPROVATA) {
                    assenze.registra(c, new Assenza(richiesta.dipendenteId(), richiesta.inizio(), richiesta.fine(),
                            richiesta.tipo(), richiesta.id()));
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        }
    }

    private void richiediTitolare(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.VALUTA_RICHIESTE)) {
            throw new SecurityException("La valutazione delle richieste è riservata al titolare.");
        }
    }
}
