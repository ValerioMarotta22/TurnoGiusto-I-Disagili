package it.disagili.turnogiusto.model;

import java.math.BigDecimal;

/**
 * Ore e retribuzione lorda di un dipendente in un periodo (US21, US18, US19).
 * I minuti di straordinario sono compresi nei minuti lavorati; ferie e permessi no.
 * La retribuzione totale comprende straordinari (con maggiorazione), ferie e permessi.
 */
public record ConsuntivoDipendente(int dipendenteId, String nome, String cognome, Ruolo ruolo,
                                   int turni, long minuti, long minutiStraordinario,
                                   BigDecimal retribuzione, BigDecimal retribuzioneStraordinario,
                                   int turniSenzaContratto, Ferie ferie) {

    /**
     * Ferie e permessi del periodo. "Non coperti" sono quelli oltre il maturato, non pagati.
     * I saldi sono ciò che resta da godere alla fine del periodo.
     */
    public record Ferie(long minutiFerie, long minutiPermesso, long minutiNonCoperti,
                        BigDecimal paga, long saldoFerie, long saldoPermessi) { }

    public String nomeCompleto() {
        return cognome + " " + nome;
    }

    public long minutiOrdinari() {
        return minuti - minutiStraordinario;
    }

    public BigDecimal retribuzioneOrdinaria() {
        return retribuzione.subtract(retribuzioneStraordinario).subtract(ferie.paga());
    }
}
