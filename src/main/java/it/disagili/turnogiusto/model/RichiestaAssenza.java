package it.disagili.turnogiusto.model;

import java.time.LocalDateTime;
import java.time.LocalTime;

/** US10/US11: richiesta ferie o permesso, distinta dall'assenza effettiva. ID zero prima del salvataggio. */
public record RichiestaAssenza(int id, int dipendenteId, String nomeDipendente, TipoAssenza tipo,
                               LocalDateTime inizio, LocalDateTime fine, String motivo,
                               StatoRichiestaAssenza stato, String notaValutazione) {
    public RichiestaAssenza {
        if (id < 0 || dipendenteId <= 0) throw new IllegalArgumentException("Dipendente non valido.");
        if (tipo != TipoAssenza.FERIE && tipo != TipoAssenza.PERMESSO) {
            throw new IllegalArgumentException("Scegli ferie oppure permesso.");
        }
        Assenza.verificaPeriodo(inizio, fine);
        if (tipo == TipoAssenza.FERIE && (!inizio.toLocalTime().equals(LocalTime.MIDNIGHT)
                || !fine.toLocalTime().equals(LocalTime.MIDNIGHT))) {
            throw new IllegalArgumentException("Le ferie comprendono giornate intere.");
        }
        motivo = motivo == null ? "" : motivo.trim();
        notaValutazione = notaValutazione == null ? "" : notaValutazione.trim();
        if (motivo.length() > 1000 || notaValutazione.length() > 1000) {
            throw new IllegalArgumentException("Motivo e nota possono contenere al massimo 1000 caratteri.");
        }
        if (stato == null) throw new IllegalArgumentException("Lo stato è obbligatorio.");
    }
}
