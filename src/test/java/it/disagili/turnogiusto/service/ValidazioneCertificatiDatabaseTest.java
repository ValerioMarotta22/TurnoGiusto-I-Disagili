package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.*;
import it.disagili.turnogiusto.repository.ValidazioneCertificatiRepository.Voce;
import it.disagili.turnogiusto.support.DatabaseDisponibilitaSupport;
import org.junit.jupiter.api.*;

import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** US15 con MySQL vero: un test per ogni criterio di accettazione, piu' i casi limite. */
class ValidazioneCertificatiDatabaseTest extends DatabaseDisponibilitaSupport {

    private final LocalDate lunedi = LocalDate.of(2027, 1, 11);
    private final byte[] pdf = "%PDF-1.4\nCertificato di prova".getBytes(StandardCharsets.UTF_8);
    private final RichiestaMalattiaRepository invii = new RichiestaMalattiaRepository();
    private final Clock ultimoGiorno = Clock.fixed(Instant.parse("2027-01-12T22:59:59Z"), ZoneId.of("Europe/Rome"));
    private final ValidazioneCertificatiService validazione = new ValidazioneCertificatiService(ultimoGiorno);
    private Utente titolare;

    @BeforeEach
    void creaTitolare() throws SQLException {
        try (Connection c = Database.getConnection(); PreparedStatement s = c.prepareStatement(
                "INSERT INTO utente(username, password_hash, tipo) VALUES (?, 'test-non-utilizzabile', 'TITOLARE')",
                Statement.RETURN_GENERATED_KEYS)) {
            s.setString(1, "us15-" + UUID.randomUUID());
            s.executeUpdate();
            try (ResultSet r = s.getGeneratedKeys()) {
                assertTrue(r.next());
                titolare = new Utente(r.getInt(1), "test", TipoUtente.TITOLARE, null, "Test", false);
            }
        }
    }

    // Gira prima della pulizia del support: le chiavi esterne vogliono via i certificati prima delle persone.
    @AfterEach
    void eliminaCertificatiETitolare() throws SQLException {
        try (Connection c = Database.getConnection();
             PreparedStatement commenti = c.prepareStatement("""
                     DELETE m FROM commento_certificato m JOIN certificato_malattia k ON k.id = m.certificato_id
                     JOIN richiesta_malattia r ON r.id = k.richiesta_id WHERE r.dipendente_id = ?""");
             PreparedStatement servizi = c.prepareStatement("""
                     DELETE s FROM certificato_servizio s JOIN certificato_malattia k ON k.id = s.certificato_id
                     JOIN richiesta_malattia r ON r.id = k.richiesta_id WHERE r.dipendente_id = ?""");
             PreparedStatement documenti = c.prepareStatement("""
                     DELETE c FROM certificato_malattia c JOIN richiesta_malattia r ON r.id = c.richiesta_id
                     WHERE r.dipendente_id = ?""");
             PreparedStatement richieste = c.prepareStatement("DELETE FROM richiesta_malattia WHERE dipendente_id = ?");
             PreparedStatement utente = c.prepareStatement("DELETE FROM utente WHERE id = ?")) {
            commenti.setInt(1, mario);
            commenti.executeUpdate();
            servizi.setInt(1, mario);
            servizi.executeUpdate();
            documenti.setInt(1, mario);
            documenti.executeUpdate();
            richieste.setInt(1, mario);
            richieste.executeUpdate();
            if (titolare != null) {
                utente.setInt(1, titolare.id());
                utente.executeUpdate();
            }
        }
    }

    // Un certificato di Mario per lunedi' e martedi', nello stato indicato.
    private int richiesta(StatoCertificato stato, String notaCaposala) throws SQLException {
        var documento = new CertificatoMalattia(lunedi, lunedi.plusDays(1), "certificato.pdf", pdf,
                stato, notaCaposala);
        return invii.salvaNuova(new RichiestaMalattia(mario, "Influenza", List.of(documento)), lunedi.atTime(8, 0));
    }

    // Un commento del caposala come lo scrive US23: il certificato si collega al servizio, poi si commenta.
    private void commenta(int certificatoId, int autoreId, LocalDate giorno, String servizio, String testo,
                          LocalDateTime quando) throws SQLException {
        esegui("INSERT IGNORE INTO certificato_servizio (certificato_id, giorno, servizio) VALUES ("
                + certificatoId + ", '" + giorno + "', '" + servizio + "')");
        try (Connection c = Database.getConnection(); PreparedStatement s = c.prepareStatement("""
                INSERT INTO commento_certificato (certificato_id, autore_id, giorno, servizio, testo, data_invio)
                VALUES (?, ?, ?, ?, ?, ?)""")) {
            s.setInt(1, certificatoId);
            s.setInt(2, autoreId);
            s.setObject(3, giorno);
            s.setString(4, servizio);
            s.setString(5, testo);
            s.setObject(6, quando);
            s.executeUpdate();
        }
    }

    private int certificatoDi(int richiestaId) throws SQLException {
        try (Connection c = Database.getConnection();
             PreparedStatement s = c.prepareStatement("SELECT id FROM certificato_malattia WHERE richiesta_id = ?")) {
            s.setInt(1, richiestaId);
            try (ResultSet r = s.executeQuery()) {
                assertTrue(r.next());
                return r.getInt(1);
            }
        }
    }

    private Optional<Voce> inElenco(int certificatoId) throws SQLException {
        return validazione.elenco(titolare).stream().filter(v -> v.id() == certificatoId).findFirst();
    }

    private Utente dipendente(int id) {
        return new Utente(1, "test", TipoUtente.DIPENDENTE, id, "Dipendente", false);
    }

    private boolean marioDisponibile(LocalDate giorno) throws SQLException {
        return new AssenzaService().disponibile(mario, giorno.atTime(12, 0), giorno.atTime(15, 0));
    }

    // Criterio 1: documento, periodo, esito del controllo e nota del caposala.
    @Test
    void ilTitolareVedeDocumentoPeriodoControlloENota() throws Exception {
        // Il controllo del caposala non cambia lo stato: US23 aggiunge solo un commento.
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        commenta(id, giulia, lunedi, "PRANZO", "Documento leggibile", lunedi.atTime(11, 0));

        Voce voce = inElenco(id).orElseThrow();

        assertEquals(lunedi, voce.dataInizio());
        assertEquals(lunedi.plusDays(1), voce.dataFine());
        assertEquals("certificato.pdf", voce.nomeFile());
        assertEquals(StatoCertificato.INVIATO, voce.stato());
        assertEquals("US03-04 Giulia Bianchi", voce.controllatoDa());
        assertEquals("11/01 pranzo - US03-04 Giulia Bianchi: Documento leggibile", voce.notaCaposala());
        assertArrayEquals(pdf, validazione.documento(titolare, id).contenutoPdf());
    }

    @Test
    void ilTitolareLeggeTuttiICommentiDeiCaposalaInOrdineDiInvio() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        commenta(id, giulia, lunedi.plusDays(1), "CENA", "Per la cena ho coperto io", lunedi.atTime(18, 0));
        commenta(id, giulia, lunedi, "PRANZO", "Per il pranzo ho coperto io", lunedi.atTime(11, 0));

        Voce voce = inElenco(id).orElseThrow();

        assertEquals("US03-04 Giulia Bianchi", voce.controllatoDa()); // un solo autore, nominato una volta
        assertEquals("""
                11/01 pranzo - US03-04 Giulia Bianchi: Per il pranzo ho coperto io
                12/01 cena - US03-04 Giulia Bianchi: Per la cena ho coperto io""", voce.notaCaposala());
    }

    @Test
    void iCommentiDiUnCertificatoNonFinisconoSuUnAltro() throws Exception {
        int commentato = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        // Stesso dipendente, nuovo periodo dopo la fine del primo certificato.
        var mercoledi = lunedi.plusDays(2);
        var secondo = new CertificatoMalattia(mercoledi, mercoledi.plusDays(1), "secondo.pdf", pdf);
        int senza = certificatoDi(invii.salvaNuova(
                new RichiestaMalattia(mario, "Seconda richiesta", List.of(secondo)), mercoledi.atTime(8, 0)));
        commenta(commentato, giulia, lunedi, "PRANZO", "Controllato", lunedi.atTime(11, 0));

        assertNotNull(inElenco(commentato).orElseThrow().controllatoDa());
        assertNull(inElenco(senza).orElseThrow().controllatoDa());
        assertNull(inElenco(senza).orElseThrow().notaCaposala());
    }

    @Test
    void ilTitolareValidaAnchePrimaDiLeggereIlControlloEIlCommentoRestaVisibile() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        commenta(id, giulia, lunedi, "PRANZO", "Le date non tornano", lunedi.atTime(11, 0));

        validazione.valida(titolare, id);

        Voce voce = inElenco(id).orElseThrow();
        assertEquals(StatoCertificato.VALIDATO, voce.stato());
        assertTrue(voce.notaCaposala().contains("Le date non tornano"));
    }

    // Decisione del gruppo: il titolare non aspetta il caposala.
    @Test
    void ilTitolareVedeEDecideSubitoUnCertificatoNonAncoraControllato() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));

        Voce voce = inElenco(id).orElseThrow();
        assertNull(voce.controllatoDa());
        assertNull(voce.notaCaposala());
        assertArrayEquals(pdf, validazione.documento(titolare, id).contenutoPdf());
        validazione.valida(titolare, id);

        assertEquals(StatoCertificato.VALIDATO, inElenco(id).orElseThrow().stato());
        assertFalse(marioDisponibile(lunedi));
    }

    @Test
    void ilTitolareRifiutaSubitoUnCertificatoNonAncoraControllato() throws Exception {
        int richiestaId = richiesta(StatoCertificato.INVIATO, null);
        int id = certificatoDi(richiestaId);

        validazione.rifiuta(titolare, id, "Documento illeggibile");

        var documento = new RichiestaMalattiaService().dettaglio(dipendente(mario), richiestaId).certificati().getFirst();
        assertEquals(StatoCertificato.RIFIUTATO, documento.stato());
        assertEquals("Documento illeggibile", documento.motivoRifiuto());
        assertTrue(marioDisponibile(lunedi));
    }

    // Criterio 2: validando, il dipendente non e' disponibile in quei giorni e il generatore ne tiene conto.
    @Test
    void validandoIlDipendenteRisultaAssenteEIlGeneratoreNonLoAssegna() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        var persona = new DipendenteRepository().trovaTutti(lunedi).stream()
                .filter(d -> d.getId() == mario).findFirst().orElseThrow();
        var generatore = new GenerazioneTurniService(new FabbisognoRepository() {
            @Override public List<Fabbisogno> trovaTutti() {
                return List.of(new Fabbisogno(Ruolo.CAMERIERE, TipoGiorno.FESTIVO, Servizio.PRANZO, 1));
            }
        }, new DipendenteRepository() {
            @Override public List<Dipendente> trovaTutti(LocalDate data) { return List.of(persona); }
        }, new DisponibilitaRepository(), null);
        assertEquals(0, generatore.generaPerRuolo(lunedi, Set.of(lunedi), List.of()).piano().postiScoperti());

        validazione.valida(titolare, id);

        assertEquals(StatoCertificato.VALIDATO, inElenco(id).orElseThrow().stato());
        assertFalse(marioDisponibile(lunedi));
        assertFalse(marioDisponibile(lunedi.plusDays(1))); // l'ultimo giorno del certificato e' compreso
        assertTrue(marioDisponibile(lunedi.plusDays(2)));
        var assenza = new AssenzaService().trovaPerDipendente(mario, lunedi.atStartOfDay(),
                lunedi.plusWeeks(1).atStartOfDay()).getFirst();
        assertEquals(TipoAssenza.MALATTIA, assenza.tipo());
        assertEquals(id, assenza.riferimentoId());
        assertEquals(1, generatore.generaPerRuolo(lunedi, Set.of(lunedi), List.of()).piano().postiScoperti());
    }

    // Criterio 3: rifiuto con motivo, dipendente informato, disponibilita' invariata.
    @Test
    void rifiutandoIlDipendenteLeggeIlMotivoERestaDisponibile() throws Exception {
        int richiestaId = richiesta(StatoCertificato.INVIATO, null);
        int id = certificatoDi(richiestaId);

        validazione.rifiuta(titolare, id, "  Manca il timbro del medico  ");

        var personale = new RichiestaMalattiaService();
        var documento = personale.dettaglio(dipendente(mario), richiestaId).certificati().getFirst();
        assertEquals(StatoCertificato.RIFIUTATO, documento.stato());
        assertEquals("Manca il timbro del medico", documento.motivoRifiuto());
        assertEquals(StatoCertificato.RIFIUTATO, personale.elencaRichieste(dipendente(mario)).getFirst().stato());
        assertTrue(marioDisponibile(lunedi));
    }

    @Test
    void senzaMotivoNonSiRifiuta() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));

        assertThrows(IllegalArgumentException.class, () -> validazione.rifiuta(titolare, id, "   "));
        assertThrows(IllegalArgumentException.class, () -> validazione.rifiuta(titolare, id, "a".repeat(2001)));

        assertEquals(StatoCertificato.INVIATO, inElenco(id).orElseThrow().stato());
    }

    // Criterio 4: solo il titolare. Il caposala e' un dipendente: non puo'.
    @Test
    void ilCaposalaNonPuoValidareNeRifiutare() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        Utente caposala = dipendente(giulia);

        assertThrows(SecurityException.class, () -> validazione.elenco(caposala));
        assertThrows(SecurityException.class, () -> validazione.documento(caposala, id));
        assertThrows(SecurityException.class, () -> validazione.valida(caposala, id));
        assertThrows(SecurityException.class, () -> validazione.rifiuta(caposala, id, "No"));

        assertEquals(StatoCertificato.INVIATO, inElenco(id).orElseThrow().stato());
        assertTrue(marioDisponibile(lunedi));
    }

    @Test
    void dallaMezzanotteDopoLaFineNonSiRegistraNessunaAssenza() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        var voce = inElenco(id).orElseThrow();
        assertFalse(validazione.scaduto(voce));
        var dopo = new ValidazioneCertificatiService(Clock.offset(ultimoGiorno, Duration.ofSeconds(1)));
        assertTrue(dopo.scaduto(voce));
        var errore = assertThrows(IllegalStateException.class, () -> dopo.valida(titolare, id));
        assertTrue(errore.getMessage().contains("scaduto"));
        assertThrows(IllegalStateException.class, () -> dopo.rifiuta(titolare, id, "Prova"));
        assertEquals(StatoCertificato.INVIATO, inElenco(id).orElseThrow().stato());
        assertTrue(marioDisponibile(lunedi));
        assertTrue(marioDisponibile(lunedi.plusDays(1)));
    }

    @Test
    void unCertificatoGiaValutatoNonSiRivaluta() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        validazione.valida(titolare, id);

        assertThrows(IllegalStateException.class, () -> validazione.valida(titolare, id));
        assertThrows(IllegalStateException.class, () -> validazione.rifiuta(titolare, id, "Ripensamento"));
    }

    @Test
    void seLAssenzaNonSiSalvaIlCertificatoRestaDaValidare() throws Exception {
        int id = certificatoDi(richiesta(StatoCertificato.INVIATO, null));
        var guasto = new ValidazioneCertificatiService(Database::getConnection,
                new ValidazioneCertificatiRepository(), new AssenzaService(new AssenzaRepository() {
                    @Override public void inserisci(Connection c, Assenza a) throws SQLException {
                        super.inserisci(c, a);
                        throw new SQLException("Errore simulato prima del commit");
                    }
                }), ultimoGiorno);

        assertThrows(SQLException.class, () -> guasto.valida(titolare, id));

        assertEquals(StatoCertificato.INVIATO, inElenco(id).orElseThrow().stato());
        assertTrue(marioDisponibile(lunedi));
    }
}
