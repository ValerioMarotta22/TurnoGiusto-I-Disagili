package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

/** Prove in memoria: non aprono PDF, JavaFX o connessioni al database. */
class CertificatoDaControllareTest {
    private CertificatoMalattia documento(StatoCertificato stato) {
        return new CertificatoMalattia(LocalDate.of(2026, 12, 8),
                LocalDate.of(2026, 12, 10), "certificato.pdf",
                new byte[]{1, 2, 3}, stato, null);
    }

    @Test
    void conservaIdentificativiEDocumentoRipulendoLeEtichette() {
        var pdf = documento(StatoCertificato.INVIATO);
        var riga = new CertificatoDaControllare(10, 3, 5, " Anna Rossi ", " Malattia ", pdf);
        assertAll(
                () -> assertEquals(10, riga.certificatoId()),
                () -> assertEquals(3, riga.richiestaId()),
                () -> assertEquals(5, riga.dipendenteId()),
                () -> assertEquals("Anna Rossi", riga.nomeDipendente()),
                () -> assertEquals("Malattia", riga.titoloRichiesta()),
                () -> assertSame(pdf, riga.certificato())
        );
    }

    @Test
    void soltantoInviatoConsenteIlControlloPreliminare() {
        // Controlliamo anche gli stati successivi: il pulsante non deve permettere
        // di ricontrollare un documento gia passato al titolare o da correggere.
        for (var stato : StatoCertificato.values()) {
            var riga = new CertificatoDaControllare(10, 3, 5, "Anna", "Malattia", documento(stato));
            assertEquals(stato == StatoCertificato.INVIATO, riga.daControllare(), stato.name());
        }
    }

    @Test
    void prorogaEOriginaleHannoIdentitaEStatiSeparati() {
        var originale = new CertificatoDaControllare(10, 3, 5, "Anna", "Malattia",
                documento(StatoCertificato.VALIDATO));
        var prorogaPdf = new CertificatoMalattia(LocalDate.of(2026, 12, 11),
                LocalDate.of(2026, 12, 12), "proroga.pdf", new byte[]{4});
        var proroga = new CertificatoDaControllare(11, 3, 5, "Anna", "Malattia", prorogaPdf);
        assertEquals(originale.richiestaId(), proroga.richiestaId());
        assertNotEquals(originale.certificatoId(), proroga.certificatoId());
        assertFalse(originale.daControllare());
        assertTrue(proroga.daControllare());
    }

    @Test
    void rifiutaOgniIdentificativoNonPositivo() {
        var pdf = documento(StatoCertificato.INVIATO);
        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CertificatoDaControllare(id, 3, 5, "Anna", "Malattia", pdf));
            assertThrows(IllegalArgumentException.class,
                    () -> new CertificatoDaControllare(10, id, 5, "Anna", "Malattia", pdf));
            assertThrows(IllegalArgumentException.class,
                    () -> new CertificatoDaControllare(10, 3, id, "Anna", "Malattia", pdf));
        }
    }

    @Test
    void rifiutaNomeOTitoloMancanti() {
        var pdf = documento(StatoCertificato.INVIATO);
        for (String testo : new String[]{null, "", " \t "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new CertificatoDaControllare(10, 3, 5, testo, "Malattia", pdf));
            assertThrows(IllegalArgumentException.class,
                    () -> new CertificatoDaControllare(10, 3, 5, "Anna", testo, pdf));
        }
    }

    @Test
    void richiedeIlDocumento() {
        assertThrows(NullPointerException.class,
                () -> new CertificatoDaControllare(10, 3, 5, "Anna", "Malattia", null));
    }
}
