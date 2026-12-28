package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.model.VoceStoricoScambio.Incarichi;
import java.sql.SQLException;
import java.time.*;
import java.util.*;

/** US16 legge anche le richieste concluse. Nessun aggiornamento dello stato o del piano. */
public class StoricoScambiRepository {
    private final FornitoreConnessioni connessioni;
    private final Clock orologio;

    public StoricoScambiRepository() {
        this(Database::getConnection, Clock.system(ZoneId.of("Europe/Rome")));
    }

    public StoricoScambiRepository(FornitoreConnessioni connessioni, Clock orologio) {
        this.connessioni = Objects.requireNonNull(connessioni);
        this.orologio = Objects.requireNonNull(orologio);
    }

    private static final String SQL = """
            SELECT r.*, CONCAT(a.nome,' ',a.cognome) AS primo, CONCAT(b.nome,' ',b.cognome) AS secondo,
                   ut.tipo AS tipo_responsabile, COALESCE(CONCAT(d.nome,' ',d.cognome),ut.username) AS autore,
                   ca.dipendente_id IS NOT NULL AS capo_a, cb.dipendente_id IS NOT NULL AS capo_b,
                   (x.id IS NULL OR y.id IS NULL OR dx.id IS NOT NULL OR dy.id IS NOT NULL) AS superata
            """ + RichiestaScambioRepository.PIANO_SCAMBI + """
            JOIN dipendente a ON a.id=r.richiedente_id
            JOIN dipendente b ON b.id=r.destinatario_id
            LEFT JOIN utente ut ON ut.id=r.responsabile_id
            LEFT JOIN dipendente d ON d.id=ut.dipendente_id
            ORDER BY r.data_richiesta DESC, r.id DESC
            """;

    public List<VoceStoricoScambio> elenco() throws SQLException {
        var risultato = new ArrayList<VoceStoricoScambio>();
        try (var c = connessioni.apri(); var s = c.prepareStatement(SQL); var rs = s.executeQuery()) {
            var ora = LocalDateTime.now(orologio);
            while (rs.next()) {
                var richiesta = RichiestaScambioRepository.leggi(rs);
                boolean primo = rs.getBoolean("capo_a"), secondo = rs.getBoolean("capo_b");
                String tipo = rs.getString("tipo_responsabile");
                var attuale = statoVisibile(richiesta, ora, rs.getBoolean("superata"), primo || secondo);
                // Lo stato dipende dal piano corrente, le etichette descrivono invece l'invio.
                var a = rs.getObject("richiedente_caposala", Boolean.class);
                var b = rs.getObject("destinatario_caposala", Boolean.class);
                var incarichi = a != null && b != null ? classifica(a, b) : incarichi(attuale, primo, secondo, tipo);
                String autore = rs.getString("autore");
                if ("TITOLARE".equals(tipo)) autore = "Titolare · " + autore;
                risultato.add(new VoceStoricoScambio(attuale, rs.getString("primo"), rs.getString("secondo"),
                        autore, rs.getString("avvisi_confermati"), incarichi));
            }
        }
        return List.copyOf(risultato);
    }

    private static Incarichi classifica(boolean primo, boolean secondo) {
        if (primo && secondo) return Incarichi.ENTRAMBI;
        if (primo) return Incarichi.RICHIEDENTE;
        if (secondo) return Incarichi.DESTINATARIO;
        return Incarichi.ORDINARIO;
    }

    // Compatibilità con richieste precedenti alla migrazione 17. Per quelle
    // decise dal titolare US12 garantisce almeno un caposala, senza specificare chi.
    static Incarichi incarichi(RichiestaScambio r, boolean primo, boolean secondo, String tipo) {
        if (r.attiva()) return classifica(primo, secondo);
        if (r.approvata() || r.stato() == StatoScambio.RIFIUTATO) {
            if ("TITOLARE".equals(tipo)) return Incarichi.ALMENO_UNO;
            if ("DIPENDENTE".equals(tipo)) return Incarichi.ORDINARIO;
        }
        return Incarichi.SCONOSCIUTI;
    }

    // La coda US12 può non essere stata riaperta dopo l'inizio di un turno.
    // Proiettiamo lo stato in memoria, senza inventare data o autore della decisione.
    private static RichiestaScambio statoVisibile(RichiestaScambio r, LocalDateTime ora,
                                                   boolean superata, boolean capo) {
        if (!r.attiva()) return r;
        var stato = r.stato();
        if (r.scadutaIl(ora)) stato = StatoScambio.SCADUTO;
        else if (superata) stato = StatoScambio.ANNULLATO;
        else if (stato != StatoScambio.IN_ATTESA_COLLEGA)
            stato = capo ? StatoScambio.IN_ATTESA_TITOLARE : StatoScambio.IN_ATTESA_CAPOSALA;
        if (stato == r.stato()) return r;
        return new RichiestaScambio(r.id(), r.richiedenteId(), r.destinatarioId(), r.turnoRichiedente(),
                r.turnoDestinatario(), stato, r.dataRichiesta(), r.motivazione(), null, null,
                stato == StatoScambio.ANNULLATO ? "Le assegnazioni originali sono cambiate." : null);
    }
}
