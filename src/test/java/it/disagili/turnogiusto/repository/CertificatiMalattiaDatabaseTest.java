package it.disagili.turnogiusto.repository;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.support.DatabaseDisponibilitaSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Prove reali MySQL delle tabelle US17, oltre ai test JDBC simulati di Antonio. */
class CertificatiMalattiaDatabaseTest extends DatabaseDisponibilitaSupport {
    private final RichiestaMalattiaRepository repository = new RichiestaMalattiaRepository();
    private final LocalDate giorno = LocalDate.of(2027, 1, 11);
    private final byte[] pdf = "%PDF-1.4\nDocumento di test\n%%EOF".getBytes(StandardCharsets.UTF_8);

    @AfterEach void eliminaSoloIRichiestiDiQuestoTest() throws SQLException {
        if (!dipendenteDiProva(mario)) return;
        // Le FK RESTRICT di Antonio restano invariate: prima documenti, poi richieste.
        try (var c = Database.getConnection();
             var documenti = c.prepareStatement("DELETE c FROM certificato_malattia c JOIN richiesta_malattia r ON r.id=c.richiesta_id WHERE r.dipendente_id=?");
             var richieste = c.prepareStatement("DELETE FROM richiesta_malattia WHERE dipendente_id=?")) {
            documenti.setInt(1, mario);
            documenti.executeUpdate();
            richieste.setInt(1, mario);
            richieste.executeUpdate();
        }
    }

    @Test void salvaERileggePdfStatoNotaEProrogaSenzaPerdereIlPrimoDocumento() throws Exception {
        var primo = new CertificatoMalattia(giorno, giorno.plusDays(1), "certificato.pdf", pdf,
                StatoCertificato.DA_CORREGGERE, "Nota di prova");
        int id = repository.salvaNuova(new RichiestaMalattia(mario, "Test schema condiviso", List.of(primo)), giorno.atTime(9, 0));
        var letto = repository.trovaPersonale(id, mario).certificati().getFirst();
        assertArrayEquals(pdf, letto.contenutoPdf());
        assertEquals(StatoCertificato.DA_CORREGGERE, letto.stato());
        assertEquals("Nota di prova", letto.notaCaposala());
        var proroga = new CertificatoMalattia(giorno.plusDays(2), giorno.plusDays(3), "proroga.pdf", pdf);
        repository.aggiungiProroga(id, mario, proroga, giorno.plusDays(2).atTime(10, 0), corrente ->
                assertEquals(1, corrente.certificati().size()));
        var documenti = repository.trovaPersonale(id, mario).certificati();
        assertEquals(2, documenti.size());
        assertArrayEquals(pdf, documenti.getFirst().contenutoPdf());
        assertEquals(StatoCertificato.INVIATO, documenti.getLast().stato());
        assertNull(documenti.getLast().notaCaposala());
        assertEquals(1, repository.trovaPerDipendente(mario).size());
        assertThrows(IllegalArgumentException.class, () -> repository.trovaPersonale(id, sara));
    }

    @Test void unPdfTroppoGrandeFaRollbackAncheDellaRichiesta() throws Exception {
        var documento = new CertificatoMalattia(giorno, giorno, "troppo-grande.pdf", new byte[5242881]);
        assertThrows(SQLException.class, () -> repository.salvaNuova(
                new RichiestaMalattia(mario, "Rollback di prova", List.of(documento)), giorno.atTime(10, 0)));
        assertTrue(repository.trovaPerDipendente(mario).isEmpty());
    }
}
