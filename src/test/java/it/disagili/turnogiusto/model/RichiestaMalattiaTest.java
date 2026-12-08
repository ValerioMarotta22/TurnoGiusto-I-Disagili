package it.disagili.turnogiusto.model;

import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Controlla i dati della richiesta in memoria, senza sessione o database.
 * La validazione delle proroghe e delle autorizzazioni spetta al service.
 */
class RichiestaMalattiaTest {
    @Test
    void titoloAccettaDuecentoCaratteriMaNonDuecentouno() {
        String limite = "a".repeat(200);
        assertEquals(limite, new RichiestaMalattia(5, " " + limite + " ",
                List.of(certificato(6))).titolo());
        assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattia(5, limite + "a", List.of(certificato(6))));
    }

    @Test
    void titoloContaICaratteriUnicodeNonLeUnitaUtf16() {
        // Ogni simbolo occupa due char Java ma un solo punto di codice Unicode.
        String simbolo = new String(Character.toChars(0x1F600));
        assertDoesNotThrow(() -> new RichiestaMalattia(5, simbolo.repeat(200), List.of(certificato(6))));
        assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattia(5, simbolo.repeat(201), List.of(certificato(6))));
    }

    private CertificatoMalattia certificato(int giorno) {
        var data = LocalDate.of(2026, 12, giorno);
        // Contenuto di esempio: questi test non verificano il formato PDF.
        return new CertificatoMalattia(data, data, "certificato.pdf", new byte[]{1});
    }

    @Test
    void conservaDipendenteTitoloEOrdineDeiCertificati() {
        var iniziale = certificato(6);
        var proroga = certificato(7);
        var richiesta = new RichiestaMalattia(5, "  Malattia  ", List.of(iniziale, proroga));
        assertEquals(5, richiesta.dipendenteId());
        assertEquals("Malattia", richiesta.titolo());
        assertEquals(List.of(iniziale, proroga), richiesta.certificati());
    }

    @Test
    void rifiutaIdentificativiNonPositivi() {
        for (int id : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new RichiestaMalattia(id, "Malattia", List.of(certificato(6))));
        }
    }

    @Test
    void richiedeUnTitoloNonVuoto() {
        for (String titolo : new String[]{null, "", " \t "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new RichiestaMalattia(5, titolo, List.of(certificato(6))));
        }
    }

    @Test
    void richiedeAlmenoUnCertificato() {
        assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattia(5, "Malattia", null));
        assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattia(5, "Malattia", List.of()));
    }

    @Test
    void rifiutaElementiNullNelloStorico() {
        // Arrays.asList ammette null: deve essere il model a rifiutarlo.
        assertThrows(IllegalArgumentException.class,
                () -> new RichiestaMalattia(5, "Malattia", Arrays.asList(certificato(6), null)));
    }

    @Test
    void modificareLaListaOriginaleNonCancellaLoStorico() {
        var iniziale = certificato(6);
        var originale = new ArrayList<>(List.of(iniziale));
        var richiesta = new RichiestaMalattia(5, "Malattia", originale);
        originale.clear();
        assertEquals(List.of(iniziale), richiesta.certificati());
    }

    @Test
    void laListaRestituitaNonConsenteAggiunteORimozioni() {
        var richiesta = new RichiestaMalattia(5, "Malattia", List.of(certificato(6)));
        assertThrows(UnsupportedOperationException.class,
                () -> richiesta.certificati().add(certificato(7)));
        assertThrows(UnsupportedOperationException.class,
                () -> richiesta.certificati().clear());
        assertEquals(1, richiesta.certificati().size());
    }
}
