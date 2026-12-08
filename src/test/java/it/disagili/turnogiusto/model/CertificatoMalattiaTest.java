package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifica il periodo del singolo certificato, interamente in memoria.
 * Le date sono fisse: i test non dipendono dal giorno di esecuzione.
 * Le regole relative al momento dell'invio saranno verificate nel service.
 */
class CertificatoMalattiaTest {
    private static final LocalDate INIZIO = LocalDate.of(2026, 12, 6);

    @Test
    void nuoviDocumentiPartonoInviatiSenzaNota() {
        var documento = certificato(INIZIO, INIZIO);
        assertEquals(StatoCertificato.INVIATO, documento.stato());
        assertNull(documento.notaCaposala());
    }

    @Test
    void conservaTuttiGliStatiConNotaERifiutaStatoMancante() {
        for (var stato : StatoCertificato.values()) {
            var documento = new CertificatoMalattia(INIZIO, INIZIO, "a.pdf", new byte[]{1}, stato, " Nota ");
            assertEquals(stato, documento.stato());
            assertEquals("Nota", documento.notaCaposala());
        }
        assertThrows(NullPointerException.class,
                () -> new CertificatoMalattia(INIZIO, INIZIO, "a.pdf", new byte[]{1}, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new CertificatoMalattia(INIZIO, INIZIO, "a.pdf", new byte[]{1}, StatoCertificato.INVIATO, "a".repeat(2001)));
    }

    @Test
    void nomeAccettaDuecentocinquantacinqueCaratteriDopoLaPulizia() {
        String limite = "a".repeat(251) + ".pdf";
        var documento = new CertificatoMalattia(INIZIO, INIZIO, " " + limite + " ", new byte[]{1});
        assertEquals(limite, documento.nomeFile());
        assertThrows(IllegalArgumentException.class,
                () -> new CertificatoMalattia(INIZIO, INIZIO, "a" + limite, new byte[]{1}));
    }

    @Test
    void nomeContaICaratteriUnicodeCompresaLEstensione() {
        String simbolo = new String(Character.toChars(0x1F600));
        assertDoesNotThrow(() -> new CertificatoMalattia(INIZIO, INIZIO,
                simbolo.repeat(251) + ".pdf", new byte[]{1}));
        assertThrows(IllegalArgumentException.class,
                () -> new CertificatoMalattia(INIZIO, INIZIO,
                        simbolo.repeat(252) + ".pdf", new byte[]{1}));
    }

    @Test
    void conservaIlPeriodoInserito() {
        var certificato = certificato(INIZIO, INIZIO.plusDays(3));
        assertEquals(INIZIO, certificato.dataInizio());
        assertEquals(INIZIO.plusDays(3), certificato.dataFine());
    }

    @Test
    void ammetteUnSoloGiornoPercheGliEstremiSonoInclusi() {
        assertDoesNotThrow(() -> certificato(INIZIO, INIZIO));
    }

    @Test
    void rifiutaUnPeriodoInvertito() {
        assertThrows(IllegalArgumentException.class,
                () -> certificato(INIZIO, INIZIO.minusDays(1)));
    }

    @Test
    void richiedeLaDataDiInizio() {
        assertThrows(NullPointerException.class,
                () -> certificato(null, INIZIO));
    }

    @Test
    void richiedeLaDataDiFine() {
        assertThrows(NullPointerException.class,
                () -> certificato(INIZIO, null));
    }

    // Byte di esempio: qui non stiamo ancora verificando il formato PDF.
    private CertificatoMalattia certificato(LocalDate inizio, LocalDate fine) {
        return new CertificatoMalattia(inizio, fine, "certificato.pdf", new byte[]{1, 2, 3});
    }

    @Test
    void richiedeUnNomeNonVuoto() {
        for (String nome : new String[]{null, "", "   "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CertificatoMalattia(INIZIO, INIZIO, nome, new byte[]{1}));
        }
    }

    @Test
    void ripulisceGliSpaziEsterniDelNome() {
        var documento = new CertificatoMalattia(INIZIO, INIZIO, " certificato.pdf ", new byte[]{1});
        assertEquals("certificato.pdf", documento.nomeFile());
    }

    @Test
    void richiedeUnAllegatoNonVuoto() {
        assertThrows(IllegalArgumentException.class,
                () -> new CertificatoMalattia(INIZIO, INIZIO, "certificato.pdf", null));
        assertThrows(IllegalArgumentException.class,
                () -> new CertificatoMalattia(INIZIO, INIZIO, "certificato.pdf", new byte[0]));
    }

    @Test
    void unaModificaAiByteOriginaliNonAlteraIlCertificato() {
        byte[] originale = {1, 2, 3};
        var documento = new CertificatoMalattia(INIZIO, INIZIO, "certificato.pdf", originale);
        originale[0] = 9;
        assertArrayEquals(new byte[]{1, 2, 3}, documento.contenutoPdf());
    }

    @Test
    void unaModificaAllaCopiaLettaNonAlteraIlCertificato() {
        var documento = certificato(INIZIO, INIZIO);
        byte[] lettura = documento.contenutoPdf();
        lettura[0] = 9;
        assertArrayEquals(new byte[]{1, 2, 3}, documento.contenutoPdf());
    }
}
