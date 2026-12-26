package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.CertificatoMalattia;
import it.disagili.turnogiusto.model.RichiestaMalattia;
import it.disagili.turnogiusto.model.Utente;
import it.disagili.turnogiusto.model.TipoUtente;
import java.util.List;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.sql.SQLException;
import it.disagili.turnogiusto.repository.RichiestaMalattiaRepository;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Regole di invio verificate in memoria: nessun database e nessuna schermata.
 * Un orologio fisso rende "oggi" indipendente dal computer e dal calendario reale.
 */
class RichiestaMalattiaServiceTest {
    private static final LocalDate OGGI = LocalDate.of(2026, 12, 6);
    private static final ZoneId ROMA = ZoneId.of("Europe/Rome");
    private final RichiestaMalattiaService service = new RichiestaMalattiaService(
            Clock.fixed(Instant.parse("2026-12-06T11:00:00Z"), ROMA));

    private Utente anna() {
        return new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna Rossi", false);
    }

    @Test
    void ilDipendenteNonPuoInviareDocumentiGiaValidatiONoteDelCaposala() {
        var validato = new CertificatoMalattia(OGGI, OGGI, "a.pdf", intestazionePdf(),
                it.disagili.turnogiusto.model.StatoCertificato.VALIDATO, null);
        var conNota = new CertificatoMalattia(OGGI, OGGI, "a.pdf", intestazionePdf(),
                it.disagili.turnogiusto.model.StatoCertificato.INVIATO, "nota non autorizzata");
        for (var documento : List.of(validato, conNota)) {
            assertThrows(IllegalArgumentException.class, () -> service.preparaRichiesta(anna(), "Malattia", documento));
            assertThrows(IllegalArgumentException.class, () -> service.verificaProroga(richiestaFinoA(OGGI.minusDays(1)), documento));
        }
    }

    @Test
    void invioProrogaControllaLoStoricoRilettoPrimaDellInserimento() throws SQLException {
        int[] inserimenti = {0};
        var repository = new RichiestaMalattiaRepository() {
            @Override public void aggiungiProroga(int id, int dipendente, CertificatoMalattia documento,
                    LocalDateTime invio, java.util.function.Consumer<RichiestaMalattia> verifica) {
                assertEquals(42, id);
                assertEquals(5, dipendente);
                verifica.accept(richiestaFinoA(OGGI));
                inserimenti[0]++;
            }
        };
        var servizio = new RichiestaMalattiaService(Clock.fixed(Instant.parse("2026-12-06T12:00:00Z"), ROMA), repository);
        assertEquals(42, servizio.inviaProroga(anna(), 42, certificato(OGGI.plusDays(1), OGGI.plusDays(3))));
        assertThrows(IllegalArgumentException.class,
                () -> servizio.inviaProroga(anna(), 42, certificato(OGGI, OGGI.plusDays(3))));
        assertEquals(1, inserimenti[0]);
    }

    @Test
    void disponibilitaDelPulsanteRispettaLaFinestraDiInvio() {
        assertTrue(service.prorogaDisponibile(richiestaFinoA(OGGI)));
        assertTrue(service.prorogaDisponibile(richiestaFinoA(OGGI.minusDays(1))));
        assertFalse(service.prorogaDisponibile(richiestaFinoA(OGGI.minusDays(2))));
        assertFalse(service.prorogaDisponibile(richiestaFinoA(OGGI.plusDays(1))));
    }

    @Test
    void dettaglioUsaIdPersonaleENonPermetteAccessoAnonimo() throws SQLException {
        int[] letture = {0};
        var repository = new RichiestaMalattiaRepository() {
            @Override public RichiestaMalattia trovaPersonale(int id, int dipendente) {
                letture[0]++;
                assertEquals(42, id); assertEquals(5, dipendente);
                return richiestaFinoA(OGGI);
            }
        };
        var servizio = new RichiestaMalattiaService(Clock.system(ROMA), repository);
        assertEquals(5, servizio.dettaglio(anna(), 42).dipendenteId());
        assertThrows(IllegalArgumentException.class, () -> servizio.dettaglio(null, 42));
        assertEquals(1, letture[0]);
    }

    @Test
    void elencoFiltraSulDipendenteDellaSessioneENonSullAccount() throws SQLException {
        var chiamate = new java.util.ArrayList<Integer>();
        var dati = List.of(new RichiestaMalattiaRepository.Riepilogo(42, "Malattia", OGGI.atStartOfDay()));
        var repository = new RichiestaMalattiaRepository() {
            @Override public List<Riepilogo> trovaPerDipendente(int id) {
                chiamate.add(id);
                return dati;
            }
        };
        var servizio = new RichiestaMalattiaService(Clock.system(ROMA), repository);
        assertEquals(dati, servizio.elencaRichieste(anna()));
        assertEquals(List.of(5), chiamate);
        assertThrows(IllegalArgumentException.class, () -> servizio.elencaRichieste(null));
        assertThrows(IllegalArgumentException.class, () -> servizio.elencaRichieste(
                new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false)));
        assertEquals(List.of(5), chiamate);
    }

    /** Memorizza la chiamata senza aprire connessioni; puo simulare un errore SQL. */
    private static class RepositoryInvio extends RichiestaMalattiaRepository {
        RichiestaMalattia salvata;
        LocalDateTime data;
        int chiamate;
        SQLException errore;

        @Override public int salvaNuova(RichiestaMalattia richiesta, LocalDateTime dataInvio) throws SQLException {
            chiamate++;
            if (errore != null) throw errore;
            salvata = richiesta;
            data = dataInvio;
            return 42;
        }
    }

    private RichiestaMalattiaService servizioInvio(RepositoryInvio repository) {
        return new RichiestaMalattiaService(
                Clock.fixed(Instant.parse("2026-12-06T11:00:00Z"), ROMA), repository);
    }

    @Test
    void invioSalvaUnaVoltaERestituisceIdDelRepository() throws SQLException {
        var repository = new RepositoryInvio();
        var documento = certificato(OGGI, OGGI.plusDays(2));
        assertEquals(42, servizioInvio(repository).inviaRichiesta(anna(), " Malattia ", documento));
        assertEquals(1, repository.chiamate);
        assertEquals(5, repository.salvata.dipendenteId());
        assertEquals("Malattia", repository.salvata.titolo());
        assertEquals(List.of(documento), repository.salvata.certificati());
        assertEquals(OGGI.atTime(12, 0), repository.data);
    }

    @Test
    void invioNonSalvaSeUtenteTitoloOPdfSonoInvalidi() {
        var repository = new RepositoryInvio();
        var invio = servizioInvio(repository);
        var documento = certificato(OGGI, OGGI);
        assertThrows(IllegalArgumentException.class, () -> invio.inviaRichiesta(null, "Malattia", documento));
        assertThrows(IllegalArgumentException.class, () -> invio.inviaRichiesta(anna(), " ", documento));
        assertThrows(IllegalArgumentException.class, () -> invio.inviaRichiesta(anna(), "Malattia", null));
        assertThrows(IllegalArgumentException.class, () -> invio.inviaRichiesta(anna(), "Malattia",
                new CertificatoMalattia(OGGI, OGGI, "falso.pdf", new byte[]{1})));
        assertThrows(IllegalArgumentException.class, () -> invio.inviaRichiesta(anna(), "Malattia",
                certificato(OGGI.plusDays(3), OGGI.plusDays(4))));
        assertEquals(0, repository.chiamate);
    }

    @Test
    void invioPropagaLErroreDiSalvataggioSenzaRestituireUnSuccesso() {
        var repository = new RepositoryInvio();
        repository.errore = new SQLException("Salvataggio fallito");
        assertSame(repository.errore, assertThrows(SQLException.class,
                () -> servizioInvio(repository).inviaRichiesta(anna(), "Malattia", certificato(OGGI, OGGI))));
        assertEquals(1, repository.chiamate);
        assertNull(repository.salvata);
    }

    @Test
    void preparaProrogaConservandoTitoloProprietarioETuttiIDocumenti() {
        var primo = certificato(OGGI.minusDays(4), OGGI.minusDays(2));
        var secondo = certificato(OGGI.minusDays(1), OGGI);
        var originale = new RichiestaMalattia(5, "Malattia", List.of(primo, secondo));
        var nuovo = certificato(OGGI.plusDays(1), OGGI.plusDays(3));
        var aggiornata = service.preparaProroga(anna(), originale, nuovo);
        assertNotSame(originale, aggiornata);
        assertEquals(5, aggiornata.dipendenteId());
        assertEquals(originale.titolo(), aggiornata.titolo());
        assertEquals(List.of(primo, secondo, nuovo), aggiornata.certificati());
        // Il documento viene aggiunto una sola volta e l'originale resta intatto.
        assertEquals(List.of(primo, secondo), originale.certificati());
        assertThrows(UnsupportedOperationException.class, () -> aggiornata.certificati().clear());
    }

    @Test
    void preparaProrogaRifiutaRichiestaAltrui() {
        var originale = richiestaFinoA(OGGI);
        var altro = new Utente(5, "luca", TipoUtente.DIPENDENTE, 8, "Luca Bianchi", false);
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaProroga(altro, originale, certificato(OGGI.plusDays(1), OGGI.plusDays(3))));
        assertEquals(1, originale.certificati().size());
    }

    @Test
    void preparaProrogaRispettaIlTermineScadutoSenzaModificareLoStorico() {
        var originale = richiestaFinoA(OGGI.minusDays(2));
        var storico = originale.certificati();
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaProroga(anna(), originale, certificato(OGGI.minusDays(1), OGGI.plusDays(2))));
        assertEquals(storico, originale.certificati());
    }

    @Test
    void preparaProrogaRifiutaPdfNonValidoESovrapposizioni() {
        var originale = richiestaFinoA(OGGI);
        var nonPdf = new CertificatoMalattia(OGGI.plusDays(1), OGGI.plusDays(2), "certificato.pdf", new byte[]{1});
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaProroga(anna(), originale, nonPdf));
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaProroga(anna(), originale, certificato(OGGI, OGGI.plusDays(2))));
        assertEquals(1, originale.certificati().size());
    }

    @Test
    void preparaProrogaNonAggiungeDueVolteLoStessoPeriodo() {
        var nuovo = certificato(OGGI.plusDays(1), OGGI.plusDays(3));
        var aggiornata = service.preparaProroga(anna(), richiestaFinoA(OGGI), nuovo);
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaProroga(anna(), aggiornata, nuovo));
        assertEquals(2, aggiornata.certificati().size());
    }

    @Test
    void preparaLaRichiestaDelDipendenteConUnSoloCertificato() {
        var documento = certificato(OGGI, OGGI.plusDays(2));
        var richiesta = service.preparaRichiesta(anna(), "  Malattia  ", documento);
        // Account 12 e anagrafica 5: la richiesta deve appartenere all'anagrafica.
        assertEquals(5, richiesta.dipendenteId());
        assertEquals("Malattia", richiesta.titolo());
        assertEquals(List.of(documento), richiesta.certificati());
        assertArrayEquals(documento.contenutoPdf(), richiesta.certificati().getFirst().contenutoPdf());
    }

    @Test
    void preparazioneRifiutaUtentiNonAbilitati() {
        var documento = certificato(OGGI, OGGI);
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRichiesta(null, "Malattia", documento));
        var titolare = new Utente(12, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRichiesta(titolare, "Malattia", documento));
    }

    @Test
    void preparazioneRifiutaTitoliMancantiOVuoti() {
        for (String titolo : new String[]{null, "", "   "}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.preparaRichiesta(anna(), titolo, certificato(OGGI, OGGI)));
        }
    }

    @Test
    void preparazioneApplicaIlControlloSullInizioFuturo() {
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRichiesta(anna(), "Malattia",
                        certificato(OGGI.plusDays(3), OGGI.plusDays(4))));
    }

    @Test
    void preparazioneRichiedeIlCertificatoEControllaIlPdf() {
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRichiesta(anna(), "Malattia", null));
        var documento = new CertificatoMalattia(OGGI, OGGI, "certificato.pdf", new byte[]{1});
        assertThrows(IllegalArgumentException.class,
                () -> service.preparaRichiesta(anna(), "Malattia", documento));
    }

    @Test
    void ilProprietarioPuoAccedereAllaPropriaRichiesta() {
        var anna = new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna Rossi", false);
        var richiesta = richiestaFinoA(OGGI);
        assertDoesNotThrow(() -> service.verificaProprietario(anna, richiesta));
        assertEquals(5, richiesta.dipendenteId());
        assertEquals(1, richiesta.certificati().size());
    }

    @Test
    void unAltroDipendenteNonPuoAccedereAncheSeIlSuoAccountHaIdDelProprietario() {
        // Account 5, ma dipendente 8: la richiesta del dipendente 5 non e sua.
        var altro = new Utente(5, "luca", TipoUtente.DIPENDENTE, 8, "Luca Bianchi", false);
        var richiesta = richiestaFinoA(OGGI);
        var errore = assertThrows(IllegalArgumentException.class,
                () -> service.verificaProprietario(altro, richiesta));
        assertTrue(errore.getMessage().contains("soltanto le tue richieste"));
        assertEquals(5, richiesta.dipendenteId());
    }

    @Test
    void ilControlloDelProprietarioRichiedeUnaRichiesta() {
        var anna = new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna Rossi", false);
        assertThrows(IllegalArgumentException.class, () -> service.verificaProprietario(anna, null));
    }

    @Test
    void senzaAccessoNonSiPuoConsultareLaRichiestaPersonale() {
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaProprietario(null, richiestaFinoA(OGGI)));
    }

    @Test
    void ilTitolareNonUsaIlPercorsoDiConsultazionePersonaleUs17() {
        // Non decide i futuri permessi US15: verifica solo il percorso personale US17.
        var titolare = new Utente(12, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaProprietario(titolare, richiestaFinoA(OGGI)));
    }

    @Test
    void invioPersonaleRichiedeUnUtenteCollegato() {
        assertThrows(IllegalArgumentException.class, () -> service.verificaDipendente(null));
    }

    @Test
    void ilTitolareNonPuoInviareUnaRichiestaPersonaleComeDipendente() {
        var titolare = new Utente(12, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(IllegalArgumentException.class, () -> service.verificaDipendente(titolare));
    }

    @Test
    void restituisceIdAnagraficaENonIdAccountDelDipendente() {
        // ID volutamente differenti: usare l'account assocerebbe la richiesta alla persona sbagliata.
        var dipendente = new Utente(12, "anna", TipoUtente.DIPENDENTE, 5, "Anna Rossi", false);
        assertEquals(5, service.verificaDipendente(dipendente));
    }

    @Test
    void ancheUnDipendentePartTimePuoInviare() {
        var dipendente = new Utente(13, "luca", TipoUtente.DIPENDENTE, 6, "Luca Bianchi", true);
        assertEquals(6, service.verificaDipendente(dipendente));
    }

    private CertificatoMalattia certificato(LocalDate inizio, LocalDate fine) {
        // Firma sufficiente per il controllo preliminare, non un PDF completo.
        return new CertificatoMalattia(inizio, fine, "certificato.pdf", intestazionePdf());
    }

    private byte[] intestazionePdf() {
        return "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
    }

    // Date valide per entrambe le operazioni: un rifiuto deve dipendere dall'allegato.
    private void rifiutatoInInvioEProroga(String nome, byte[] contenuto, String motivo) {
        var documento = new CertificatoMalattia(OGGI, OGGI, nome, contenuto);
        var iniziale = assertThrows(IllegalArgumentException.class,
                () -> service.verificaCertificatoIniziale(documento));
        var proroga = assertThrows(IllegalArgumentException.class,
                () -> service.verificaProroga(richiestaFinoA(OGGI.minusDays(1)), documento));
        assertTrue(iniziale.getMessage().contains(motivo));
        assertTrue(proroga.getMessage().contains(motivo));
    }

    @Test
    void accettaEstensionePdfAncheMaiuscolaInEntrambiGliInvii() {
        for (String nome : List.of("certificato.pdf", "certificato.PDF", "certificato.PdF")) {
            var documento = new CertificatoMalattia(OGGI, OGGI, nome, intestazionePdf());
            assertDoesNotThrow(() -> service.verificaCertificatoIniziale(documento));
            assertDoesNotThrow(() -> service.verificaProroga(richiestaFinoA(OGGI.minusDays(1)), documento));
        }
    }

    @Test
    void rifiutaEstensioneErrataAncheConFirmaPdf() {
        for (String nome : List.of("certificato.txt", "certificato.pdf.exe", "certificato")) {
            rifiutatoInInvioEProroga(nome, intestazionePdf(), "estensione");
        }
    }

    @Test
    void rifiutaContenutoTroppoCortoPerLaFirma() {
        rifiutatoInInvioEProroga("certificato.pdf", new byte[]{1}, "intestazione");
    }

    @Test
    void rinominareUnFileInPdfNonBasta() {
        rifiutatoInInvioEProroga("certificato.pdf",
                "documento di testo".getBytes(StandardCharsets.US_ASCII), "intestazione");
    }

    @Test
    void rifiutaUnaFirmaQuasiCorretta() {
        // Verifica anche l'ultimo carattere della firma, non solo il prefisso %PDF.
        rifiutatoInInvioEProroga("certificato.pdf",
                "%PDFX1.7".getBytes(StandardCharsets.US_ASCII), "intestazione");
    }

    private byte[] documentoDiDimensione(int dimensione) {
        byte[] contenuto = new byte[dimensione];
        byte[] firma = intestazionePdf();
        System.arraycopy(firma, 0, contenuto, 0, firma.length);
        return contenuto;
    }

    @Test
    void ammetteEsattamenteCinqueMiBInEntrambiGliInvii() {
        var documento = new CertificatoMalattia(OGGI, OGGI, "certificato.pdf",
                documentoDiDimensione(5 * 1024 * 1024));
        assertDoesNotThrow(() -> service.verificaCertificatoIniziale(documento));
        assertDoesNotThrow(() -> service.verificaProroga(richiestaFinoA(OGGI.minusDays(1)), documento));
    }

    @Test
    void rifiutaUnByteOltreIlLimiteInEntrambiGliInvii() {
        rifiutatoInInvioEProroga("certificato.pdf",
                documentoDiDimensione(5 * 1024 * 1024 + 1), "5 MiB");
    }

    private RichiestaMalattia richiestaFinoA(LocalDate fine) {
        return new RichiestaMalattia(5, "Malattia",
                List.of(certificato(fine.minusDays(2), fine)));
    }

    @Test
    void accettaProrogaDaDomaniSenzaModificareLoStorico() {
        var richiesta = richiestaFinoA(OGGI);
        var storico = richiesta.certificati();
        assertDoesNotThrow(() -> service.verificaProroga(richiesta,
                certificato(OGGI.plusDays(1), OGGI.plusDays(4))));
        // Verificare non significa aggiungere o salvare un nuovo documento.
        assertEquals(storico, richiesta.certificati());
        assertEquals(1, richiesta.certificati().size());
    }

    @Test
    void accettaProrogaContinuaCheIniziaOggi() {
        assertDoesNotThrow(() -> service.verificaProroga(richiestaFinoA(OGGI.minusDays(1)),
                certificato(OGGI, OGGI.plusDays(2))));
    }

    @Test
    void rifiutaProrogaContinuaConTermineDiInvioScaduto() {
        assertThrows(IllegalArgumentException.class, () -> service.verificaProroga(richiestaFinoA(OGGI.minusDays(2)),
                certificato(OGGI.minusDays(1), OGGI.plusDays(2))));
    }

    @Test
    void scadenzaUndiciConsenteInvioUndiciEDodiciMaNonTredici() {
        var scadenza = LocalDate.of(2026, 12, 11);
        var richiesta = richiestaFinoA(scadenza);
        var proroga = certificato(scadenza.plusDays(1), scadenza.plusDays(4));
        for (int giorno : new int[]{11, 12, 13}) {
            var dataInvio = LocalDate.of(2026, 12, giorno);
            var controllo = new RichiestaMalattiaService(Clock.fixed(
                    dataInvio.atTime(12, 0).atZone(ROMA).toInstant(), ROMA));
            if (giorno <= 12) {
                assertDoesNotThrow(() -> controllo.verificaProroga(richiesta, proroga));
            } else {
                var errore = assertThrows(IllegalArgumentException.class,
                        () -> controllo.verificaProroga(richiesta, proroga));
                assertTrue(errore.getMessage().contains("nuova richiesta"));
                // Il 13 non si può recuperare il 12 con una richiesta retrodatata.
                assertThrows(IllegalArgumentException.class,
                        () -> controllo.preparaRichiesta(anna(), "Nuovo certificato", proroga));
                assertDoesNotThrow(() -> controllo.preparaRichiesta(anna(), "Nuovo certificato",
                        certificato(dataInvio, proroga.dataFine())));
            }
        }
        assertEquals(1, richiesta.certificati().size());
        assertEquals(scadenza, richiesta.certificati().getFirst().dataFine());
    }

    @Test
    void termineInclusivoFinoAMezzanotteItaliana() {
        var scadenza = LocalDate.of(2026, 12, 11);
        var richiesta = richiestaFinoA(scadenza);
        var proroga = certificato(scadenza.plusDays(1), scadenza.plusDays(3));
        // Dicembre: a Roma UTC+1. Alle 23:59:59 del 12 l'invio e ancora ammesso.
        var prima = new RichiestaMalattiaService(
                Clock.fixed(Instant.parse("2026-12-12T22:59:59Z"), ROMA));
        var dopo = new RichiestaMalattiaService(
                Clock.fixed(Instant.parse("2026-12-12T23:00:00Z"), ROMA));
        assertDoesNotThrow(() -> prima.verificaProroga(richiesta, proroga));
        assertThrows(IllegalArgumentException.class, () -> dopo.verificaProroga(richiesta, proroga));
    }

    @Test
    void ilTermineSegueLaScadenzaDellUltimoCertificatoDelloStorico() {
        var richiesta = new RichiestaMalattia(5, "Malattia", List.of(
                certificato(OGGI.minusDays(5), OGGI.minusDays(3)),
                certificato(OGGI.minusDays(2), OGGI)));
        assertDoesNotThrow(() -> service.verificaProroga(richiesta,
                certificato(OGGI.plusDays(1), OGGI.plusDays(3))));
        assertEquals(2, richiesta.certificati().size());
    }

    @Test
    void rifiutaSovrapposizioniEGiorniScoperti() {
        var richiesta = richiestaFinoA(OGGI);
        for (LocalDate inizio : List.of(OGGI.minusDays(1), OGGI, OGGI.plusDays(2))) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.verificaProroga(richiesta, certificato(inizio, OGGI.plusDays(4))));
        }
        assertEquals(OGGI, richiesta.certificati().getFirst().dataFine());
    }

    @Test
    void rifiutaProrogaContinuaMaInviataTroppoInAnticipo() {
        // La continuita e rispettata, ma l'inizio e dopodomani.
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaProroga(richiestaFinoA(OGGI.plusDays(1)),
                        certificato(OGGI.plusDays(2), OGGI.plusDays(4))));
    }

    @Test
    void usaLaFinePiuRecenteIndipendentementeDallOrdineDellaLista() {
        var richiesta = new RichiestaMalattia(5, "Malattia", List.of(
                certificato(OGGI, OGGI), certificato(OGGI.minusDays(2), OGGI.minusDays(1))));
        assertDoesNotThrow(() -> service.verificaProroga(richiesta,
                certificato(OGGI.plusDays(1), OGGI.plusDays(2))));
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaProroga(richiesta, certificato(OGGI, OGGI.plusDays(2))));
    }

    @Test
    void prorogaAttraversaIlCambioDiAnno() {
        var fineAnno = LocalDate.of(2026, 12, 31);
        var serviceFineAnno = new RichiestaMalattiaService(
                Clock.fixed(Instant.parse("2026-12-31T12:00:00Z"), ROMA));
        assertDoesNotThrow(() -> serviceFineAnno.verificaProroga(richiestaFinoA(fineAnno),
                certificato(fineAnno.plusDays(1), fineAnno.plusDays(3))));
    }

    @Test
    void prorogaRichiedeRichiestaEDocumento() {
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaProroga(null, certificato(OGGI, OGGI)));
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaProroga(richiestaFinoA(OGGI), null));
    }

    @Test
    void rifiutaMalattiaIniziataIeriConFineFutura() {
        assertThrows(IllegalArgumentException.class, () -> service.verificaCertificatoIniziale(
                certificato(OGGI.minusDays(1), OGGI.plusDays(2))));
    }

    @Test
    void accettaUnSoloGiornoCheCoincideConOggi() {
        assertDoesNotThrow(() -> service.verificaCertificatoIniziale(certificato(OGGI, OGGI)));
    }

    @Test
    void rifiutaUnPeriodoGiaTerminato() {
        assertThrows(IllegalArgumentException.class, () -> service.verificaCertificatoIniziale(
                certificato(OGGI.minusDays(3), OGGI.minusDays(1))));
    }

    @Test
    void rifiutaIlCertificatoInizialeOltreDueGiorni() {
        var errore = assertThrows(IllegalArgumentException.class,
                () -> service.verificaCertificatoIniziale(
                        certificato(OGGI.plusDays(3), OGGI.plusDays(4))));
        assertTrue(errore.getMessage().contains("data di inizio"));
    }

    @Test
    void salvaAncheConInizioDomaniODopodomani() throws SQLException {
        // Il limite e inclusivo e deve valere anche nel percorso completo di invio.
        for (int anticipo : new int[]{1, 2}) {
            var repository = new RepositoryInvio();
            var documento = certificato(OGGI.plusDays(anticipo), OGGI.plusDays(5));
            assertEquals(42, servizioInvio(repository).inviaRichiesta(anna(), "Malattia", documento));
            assertEquals(documento, repository.salvata.certificati().getFirst());
            assertEquals(1, repository.chiamate);
        }
    }

    @Test
    void rifiutaUnCertificatoMancante() {
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaCertificatoIniziale(null));
    }

    @Test
    void richiedeUnOrologio() {
        assertThrows(NullPointerException.class, () -> new RichiestaMalattiaService(null));
    }

    @Test
    void usaLaDataItalianaAncheQuandoInUtcEAncoraIlGiornoPrima() {
        // A Roma sono le 00:30 del 6 dicembre, mentre in UTC e ancora il 5.
        var mezzanotteItaliana = new RichiestaMalattiaService(
                Clock.fixed(Instant.parse("2026-12-05T23:30:00Z"), ROMA));
        assertDoesNotThrow(() -> mezzanotteItaliana.verificaCertificatoIniziale(
                certificato(OGGI.plusDays(2), OGGI.plusDays(2))));
        assertThrows(IllegalArgumentException.class,
                () -> mezzanotteItaliana.verificaCertificatoIniziale(
                        certificato(OGGI.plusDays(3), OGGI.plusDays(3))));
    }
}
