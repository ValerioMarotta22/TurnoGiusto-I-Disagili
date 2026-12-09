package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.Assenza;
import it.disagili.turnogiusto.model.StatoCertificato;
import it.disagili.turnogiusto.model.TipoAssenza;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.repository.AssenzaRepository;
import it.disagili.turnogiusto.repository.Database;
import it.disagili.turnogiusto.repository.FornitoreConnessioni;
import it.disagili.turnogiusto.repository.ValidazioneCertificatiRepository;
import it.disagili.turnogiusto.repository.ValidazioneCertificatiRepository.Documento;
import it.disagili.turnogiusto.repository.ValidazioneCertificatiRepository.Voce;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/**
 * US15: il titolare valida o rifiuta i certificati medici. Ha lui la responsabilita' dei contratti:
 * puo' decidere appena il certificato e' inviato, senza aspettare il caposala. Il caposala controlla
 * e lascia una nota (US23), che il titolare legge se c'e', ma non puo' validare.
 * Validando, i giorni del certificato diventano un'assenza per malattia: esito e assenza si salvano
 * insieme, oppure nessuno dei due.
 */
public class ValidazioneCertificatiService {

    public static final int MOTIVO_MASSIMO = 2000;

    private final FornitoreConnessioni connessioni;
    private final ValidazioneCertificatiRepository certificati;
    private final AssenzaService assenze;

    public ValidazioneCertificatiService() {
        this(Database::getConnection, new ValidazioneCertificatiRepository(),
                new AssenzaService(new AssenzaRepository()));
    }

    public ValidazioneCertificatiService(FornitoreConnessioni connessioni,
                                         ValidazioneCertificatiRepository certificati, AssenzaService assenze) {
        this.connessioni = Objects.requireNonNull(connessioni);
        this.certificati = Objects.requireNonNull(certificati);
        this.assenze = Objects.requireNonNull(assenze);
    }

    public List<Voce> elenco(Utente utente) throws SQLException {
        richiediTitolare(utente);
        return certificati.trovaPerIlTitolare();
    }

    public Documento documento(Utente utente, int certificatoId) throws SQLException {
        richiediTitolare(utente);
        return certificati.trovaDocumento(certificatoId)
                .orElseThrow(() -> new IllegalArgumentException("Documento non disponibile."));
    }

    public void valida(Utente utente, int certificatoId) throws SQLException {
        valuta(utente, certificatoId, StatoCertificato.VALIDATO, null);
    }

    public void rifiuta(Utente utente, int certificatoId, String motivo) throws SQLException {
        richiediTitolare(utente);
        String testo = motivo == null ? "" : motivo.strip();
        if (testo.isEmpty()) {
            throw new IllegalArgumentException("Scrivi il motivo del rifiuto: il dipendente lo leggerà.");
        }
        if (testo.codePointCount(0, testo.length()) > MOTIVO_MASSIMO) {
            throw new IllegalArgumentException("Il motivo supera i " + MOTIVO_MASSIMO + " caratteri.");
        }
        valuta(utente, certificatoId, StatoCertificato.RIFIUTATO, testo);
    }

    private void valuta(Utente utente, int certificatoId, StatoCertificato esito, String motivo) throws SQLException {
        richiediTitolare(utente);
        if (certificatoId <= 0) throw new IllegalArgumentException("Seleziona un certificato.");
        try (Connection c = connessioni.apri()) {
            c.setAutoCommit(false);
            try {
                Voce voce = certificati.blocca(c, certificatoId)
                        .orElseThrow(() -> new IllegalArgumentException("Certificato non trovato."));
                if (voce.stato() != StatoCertificato.INVIATO) {
                    throw new IllegalStateException("Il certificato ha già una decisione. Aggiorna l'elenco.");
                }
                certificati.aggiornaEsito(c, certificatoId, esito, motivo, utente.id());
                if (esito == StatoCertificato.VALIDATO) {
                    // Il certificato indica giorni interi, estremi compresi; l'assenza ha la fine esclusa.
                    assenze.registra(c, new Assenza(voce.dipendenteId(), voce.dataInizio().atStartOfDay(),
                            voce.dataFine().plusDays(1).atStartOfDay(), TipoAssenza.MALATTIA, certificatoId));
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                try { c.rollback(); } catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        }
    }

    private void richiediTitolare(Utente utente) {
        if (!Autorizzazioni.consentita(utente, Funzione.VALIDA_CERTIFICATI)) {
            throw new SecurityException("La validazione dei certificati è riservata al titolare.");
        }
    }
}
