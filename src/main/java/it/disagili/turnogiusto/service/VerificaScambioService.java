package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.AssegnazioneTurno;
import it.disagili.turnogiusto.model.Contratto;
import it.disagili.turnogiusto.model.PianoSettimanale;
import it.disagili.turnogiusto.model.RichiestaScambio;
import it.disagili.turnogiusto.model.RiferimentoTurno;
import it.disagili.turnogiusto.model.Turno;
import it.disagili.turnogiusto.service.vincoli.VerificatoreVincoliUS07;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Gestisce la verifica preventiva degli scambi di turno.
 *
 * US12: controlla la situazione attuale del piano prima
 * di consentire l'approvazione dello scambio.
 *
 * Questa classe lavora in memoria e non salva dati.
 */
public class VerificaScambioService {

    // Riutilizziamo gli stessi controlli US07 utilizzati
    // nella generazione e nella modifica manuale del piano.
    private final VerificatorePropostaTurni verificatore;

    public VerificaScambioService() {
        this(new VerificatoreVincoliUS07());
    }

    // Permette di utilizzare un verificatore personalizzato durante i test JUnit.
    public VerificaScambioService(VerificatorePropostaTurni verificatore) {
        this.verificatore = Objects.requireNonNull(verificatore);
    }

    /**
     * Cerca nel piano attuale il turno indicato
     * nella richiesta originale.
     *
     * Verifica anche che il dipendente occupi
     * ancora il posto che vuole scambiare.
     */
    public Turno trovaTurnoAssegnato(
            PianoSettimanale piano,
            RiferimentoTurno riferimento,
            int dipendenteId
    ) {

        Objects.requireNonNull(piano,
                "Il piano settimanale è obbligatorio.");

        Objects.requireNonNull(riferimento,
                "Il riferimento al turno è obbligatorio.");

        if (dipendenteId <= 0) {
            throw new IllegalArgumentException(
                    "Identificativo del dipendente non valido."
            );
        }

        // Cerca la riga corrispondente al turno originale.
        Turno turno = piano.turni()
                .stream()
                .filter(riferimento::corrispondeA)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Il turno richiesto non è più presente nel piano."
                ));

        // Controlla che il dipendente sia ancora assegnato.
        boolean presente = turno.assegnazioni()
                .stream()
                .anyMatch(assegnazione ->
                        assegnazione.dipendenteId() == dipendenteId
                );

        if (!presente) {
            throw new IllegalArgumentException(
                    "Il dipendente non è più assegnato al turno richiesto."
            );
        }

        return turno;
    }

    /**
     * Simula la sostituzione di un dipendente all'interno
     * di un turno senza modificare il piano originale.
     *
     * Conserva ruolo, orari, fabbisogno e assegnazioni
     * degli altri dipendenti.
     */
    private Turno sostituisciDipendente(
            Turno turno,
            int dipendenteUscenteId,
            int dipendenteEntranteId
    ) {

        Objects.requireNonNull(turno,
                "Il turno è obbligatorio.");

        if (dipendenteUscenteId <= 0 || dipendenteEntranteId <= 0) {
            throw new IllegalArgumentException(
                    "Identificativi dei dipendenti non validi."
            );
        }

        if (dipendenteUscenteId == dipendenteEntranteId) {
            throw new IllegalArgumentException(
                    "I dipendenti devono essere differenti."
            );
        }

        // Impedisce di assegnare due volte lo stesso
        // dipendente alla medesima riga del piano.
        boolean giaPresente = turno.assegnazioni()
                .stream()
                .anyMatch(assegnazione ->
                        assegnazione.dipendenteId()
                                == dipendenteEntranteId
                );

        if (giaPresente) {
            throw new IllegalArgumentException(
                    "Il dipendente è già assegnato a questo turno."
            );
        }

        // Creiamo una nuova lista per conservare
        // intatte le assegnazioni originali.
        var nuoveAssegnazioni =
                new ArrayList<AssegnazioneTurno>();

        boolean sostituzioneEffettuata = false;

        for (AssegnazioneTurno assegnazione : turno.assegnazioni()) {

            if (assegnazione.dipendenteId() == dipendenteUscenteId) {

                // Il dipendente entrante assume gli orari
                // del turno che sta ricevendo.
                nuoveAssegnazioni.add(
                        new AssegnazioneTurno(
                                dipendenteEntranteId,
                                turno.inizio(),
                                turno.fine()
                        )
                );

                sostituzioneEffettuata = true;

            } else {

                // Gli altri dipendenti rimangono invariati.
                nuoveAssegnazioni.add(assegnazione);
            }
        }

        if (!sostituzioneEffettuata) {
            throw new IllegalArgumentException(
                    "Il dipendente uscente non è assegnato al turno."
            );
        }

        // Restituisce una nuova versione del turno.
        return new Turno(
                turno.servizio(),
                turno.ruolo(),
                turno.inizio(),
                turno.fine(),
                turno.postiRichiesti(),
                nuoveAssegnazioni
        );
    }

    /**
     * Simula lo scambio di due turni della stessa settimana.
     * US07 potrà verificare il piano completo prima che il responsabile
     * decida se approvare. Qui non salviamo né il piano né la decisione.
     */
    public PianoSettimanale simulaScambio(
            PianoSettimanale piano,
            RichiestaScambio richiesta
    ) {
        Objects.requireNonNull(piano, "Il piano settimanale è obbligatorio.");
        Objects.requireNonNull(richiesta, "La richiesta di scambio è obbligatoria.");

        // Il collega deve aver già accettato e la decisione finale deve essere aperta.
        if (!richiesta.daValutareCaposala() && !richiesta.daValutareTitolare()) {
            throw new IllegalArgumentException("La richiesta non è in attesa di approvazione.");
        }

        // Una modifica del piano successiva alla richiesta può aver spostato
        // uno dei due dipendenti. Ricontrolliamo entrambi prima dello scambio.
        Turno turnoRichiedente = trovaTurnoAssegnato(
                piano, richiesta.turnoRichiedente(), richiesta.richiedenteId());
        Turno turnoDestinatario = trovaTurnoAssegnato(
                piano, richiesta.turnoDestinatario(), richiesta.destinatarioId());

        // Ogni dipendente prende gli orari del turno che riceve.
        // Se la seconda sostituzione fallisce, la prima resta solo una copia locale.
        Turno primoTurnoModificato = sostituisciDipendente(
                turnoRichiedente, richiesta.richiedenteId(), richiesta.destinatarioId());
        Turno secondoTurnoModificato = sostituisciDipendente(
                turnoDestinatario, richiesta.destinatarioId(), richiesta.richiedenteId());

        var nuoviTurni = new ArrayList<Turno>();
        for (Turno turno : piano.turni()) {
            // trovaTurnoAssegnato restituisce proprio gli oggetti presenti nella lista.
            if (turno == turnoRichiedente) {
                nuoviTurni.add(primoTurnoModificato);
            } else if (turno == turnoDestinatario) {
                nuoviTurni.add(secondoTurnoModificato);
            } else {
                nuoviTurni.add(turno);
            }
        }

        // Lo scambio di posto non trasferisce automaticamente l'incarico di caposala.
        return new PianoSettimanale(piano.inizioSettimana(), nuoviTurni, piano.caposala());
    }

    /**
     * Verifica i vincoli US07 sul piano risultante
     * dallo scambio tra i due dipendenti.
     *
     * Restituisce gli eventuali avvisi che dovranno
     * essere mostrati al responsabile.
     */
    public List<String> verificaScambio(
            PianoSettimanale piano,
            RichiestaScambio richiesta,
            List<AssegnazioneTurno> confinanti,
            List<Contratto> contratti
    ) {

        Objects.requireNonNull(confinanti,
                "I turni confinanti sono obbligatori.");

        Objects.requireNonNull(contratti,
                "I contratti sono obbligatori.");

        // Simuliamo entrambe le sostituzioni.
        PianoSettimanale pianoSimulato =
                simulaScambio(piano, richiesta);

        // Controlliamo il piano completo risultante.
        return verificatore.verificaPiano(
                pianoSimulato,
                confinanti,
                contratti
        );
    }
}
