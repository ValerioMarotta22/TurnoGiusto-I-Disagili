package it.disagili.turnogiusto.service;

import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.repository.GestioneCaposalaRepository;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Autorizzazione US23 con dati costruiti in memoria: nessun database o JavaFX.
 * Le prove non dimostrano ancora la lettura del piano aggiornato dal repository.
 */
class GestioneCaposalaServiceTest {
    private static final LocalDate LUNEDI = LocalDate.of(2026, 12, 7);
    // ID account 100 diverso dall'ID dipendente 5: non devono essere confusi.
    private static final Utente ANNA = new Utente(100, "anna", TipoUtente.DIPENDENTE, 5, "Anna", false);
    private static final AccessoServizioCaposala ACCESSO =
            new AccessoServizioCaposala("ABC123", 5, LUNEDI, Servizio.CENA);
    private final GestioneCaposalaService service = alMomento(LUNEDI.atTime(12, 0));

    @Test void colleghiUsaIdentitaDellaSessioneENegaTitolareEAnonimo() throws SQLException {
        int[] letture = {0};
        var repository = new GestioneCaposalaRepository() {
            @Override public List<CollegaServizio> colleghi(String codice,int id) {
                assertEquals("ABC123",codice); assertEquals(5,id);
                letture[0]++; return List.of();
            }
        };
        var gestione = new GestioneCaposalaService(repository);
        assertTrue(gestione.colleghi(ANNA,"ABC123").isEmpty());
        assertThrows(IllegalArgumentException.class,()->gestione.colleghi(null,"ABC123"));
        var titolare = new Utente(1,"titolare",TipoUtente.TITOLARE,null,"Titolare",false);
        assertThrows(IllegalArgumentException.class,()->gestione.colleghi(titolare,"ABC123"));
        assertEquals(1,letture[0]);
    }

    @Test
    void documentiECommentiUsanoIdentitaDipendenteEScartanoTitolare() throws SQLException {
        var chiamate = new java.util.ArrayList<String>();
        var documenti = new it.disagili.turnogiusto.repository.CertificatiCaposalaRepository() {
            @Override public List<Riepilogo> elenco(String codice, int id) {
                assertEquals("ABC123", codice); assertEquals(5, id);
                chiamate.add("elenco"); return List.of();
            }
            @Override public Dettaglio dettaglio(String codice, int id, int certificato) {
                assertEquals("ABC123", codice); assertEquals(5, id); assertEquals(42, certificato);
                chiamate.add("dettaglio"); return null;
            }
            @Override public void aggiungiCommento(String codice, int id, int certificato, String testo) {
                assertEquals("ABC123", codice); assertEquals(5, id); assertEquals(42, certificato);
                assertEquals("Nota", testo); chiamate.add("commento");
            }
        };
        var gestione = new GestioneCaposalaService(new GestioneCaposalaRepository(),
                java.time.Clock.systemUTC(), documenti);
        gestione.certificati(ANNA,"ABC123");
        gestione.dettaglioCertificato(ANNA,"ABC123",42);
        gestione.commenta(ANNA,"ABC123",42,"Nota");
        assertEquals(List.of("elenco","dettaglio","commento"),chiamate);
        for (Utente utente : new Utente[]{null,
                new Utente(1,"titolare",TipoUtente.TITOLARE,null,"Titolare",false)}) {
            assertThrows(IllegalArgumentException.class, () -> gestione.certificati(utente,"ABC123"));
            assertThrows(IllegalArgumentException.class, () -> gestione.dettaglioCertificato(utente,"ABC123",42));
            assertThrows(IllegalArgumentException.class, () -> gestione.commenta(utente,"ABC123",42,"Nota"));
        }
        assertEquals(3,chiamate.size());
    }

    @Test
    void visibilitaMenuUsaSoloIlDipendenteDellaSessione() throws SQLException {
        int[] chiamate = {0};
        boolean[] disponibile = {true};
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non aprire connessioni");
        }) {
            @Override public boolean haServiziComeCaposala(int id) {
                assertEquals(5, id);
                chiamate[0]++;
                return disponibile[0];
            }
        };
        var gestione = new GestioneCaposalaService(repository);
        assertFalse(gestione.puoVedereGestioneCaposala(null));
        assertFalse(gestione.puoVedereGestioneCaposala(
                new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false)));
        assertEquals(0, chiamate[0]);
        assertTrue(gestione.puoVedereGestioneCaposala(ANNA));
        disponibile[0] = false;
        assertFalse(gestione.puoVedereGestioneCaposala(ANNA));
        assertEquals(2, chiamate[0]);
    }

    private GestioneCaposalaService alMomento(java.time.LocalDateTime momento) {
        var zona = java.time.ZoneId.of("Europe/Rome");
        return new GestioneCaposalaService(new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non aprire il database");
        }), java.time.Clock.fixed(momento.atZone(zona).toInstant(), zona));
    }

    @Test
    void scadenzaEsattaDellaCenaDomenicale() {
        var domenica = LUNEDI.plusDays(6);
        var fine = domenica.plusDays(1).atTime(0, 30);
        var accesso = new AccessoServizioCaposala("DOM123", 5, domenica, Servizio.CENA);
        var piano = new PianoSettimanale(LUNEDI, List.of(turno(domenica, Servizio.CENA, 5)),
                List.of(new AssegnazioneCaposala(domenica, Servizio.CENA, 5)));
        assertSame(accesso, alMomento(fine.minusMinutes(1)).verificaAccesso(ANNA, "DOM123", accesso, piano));
        assertThrows(IllegalArgumentException.class,
                () -> alMomento(fine).verificaAccesso(ANNA, "DOM123", accesso, piano));
        assertThrows(IllegalArgumentException.class,
                () -> alMomento(fine.plusMinutes(1)).verificaAccesso(ANNA, "DOM123", accesso, piano));
    }

    @Test
    void scadenzaUsaLaFinePiuTardaTraIRuoliDelSoloServizio() {
        var inizio = LUNEDI.atTime(18, 0);
        var fineAnna = LUNEDI.plusDays(1).atStartOfDay();
        var anna = new Turno(Servizio.CENA, Ruolo.CAMERIERE, inizio, fineAnna, 1,
                List.of(new AssegnazioneTurno(5, inizio, fineAnna)));
        var altro = new Turno(Servizio.CENA, Ruolo.LAVAPIATTI, inizio, fineAnna.plusMinutes(30), 1, List.of());
        var piano = new PianoSettimanale(LUNEDI, List.of(anna, altro, turno(LUNEDI.plusDays(1), Servizio.CENA, 6)),
                List.of(new AssegnazioneCaposala(LUNEDI, Servizio.CENA, 5)));
        assertSame(ACCESSO, alMomento(fineAnna.plusMinutes(15)).verificaAccesso(ANNA, "ABC123", ACCESSO, piano));
        assertThrows(IllegalArgumentException.class,
                () -> alMomento(fineAnna.plusMinutes(30)).verificaAccesso(ANNA, "ABC123", ACCESSO, piano));
    }

    @Test
    void accessoDaCodiceUsaLaSessioneELaLetturaAggiornata() throws SQLException {
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Nessun database reale");
        }) {
            @Override public java.util.Optional<AccessoServizioCaposala> trovaAccesso(String codice, int id) {
                assertEquals("ABC123", codice);
                assertEquals(5, id);
                return java.util.Optional.of(ACCESSO);
            }
        };
        assertSame(ACCESSO, new GestioneCaposalaService(repository).accedi(ANNA, " ABC123 "));
    }

    @Test
    void accessoNonTrovatoVieneRifiutatoESqlRimaneErroreTecnico() {
        SQLException errore = new SQLException("Lettura fallita");
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Nessun database reale");
        }) {
            @Override public java.util.Optional<AccessoServizioCaposala> trovaAccesso(String codice, int id)
                    throws SQLException {
                if (codice.equals("ERRORE")) throw errore;
                return java.util.Optional.empty();
            }
        };
        var gestione = new GestioneCaposalaService(repository);
        assertThrows(IllegalArgumentException.class, () -> gestione.accedi(ANNA, "ALTRO"));
        assertSame(errore, assertThrows(SQLException.class, () -> gestione.accedi(ANNA, "ERRORE")));
    }

    @Test
    void accessoSenzaSessioneODatiNonInterrogaIlDatabase() {
        var gestione = new GestioneCaposalaService(new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non deve aprire connessioni");
        }));
        var titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(IllegalArgumentException.class, () -> gestione.accedi(null, "ABC123"));
        assertThrows(IllegalArgumentException.class, () -> gestione.accedi(titolare, "ABC123"));
        assertThrows(IllegalArgumentException.class, () -> gestione.accedi(ANNA, null));
        assertThrows(IllegalArgumentException.class, () -> gestione.accedi(ANNA, "  "));
    }

    @Test
    void richiedeIlCodiceConLIdentitaDellaSessione() throws SQLException {
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non aprire connessioni reali");
        }) {
            @Override
            public AccessoServizioCaposala ottieniOCreaAccesso(int id, LocalDate giorno, Servizio servizio) {
                assertEquals(5, id); // ID anagrafico, non ID account 100.
                assertEquals(LUNEDI, giorno);
                assertEquals(Servizio.CENA, servizio);
                return ACCESSO;
            }
        };
        assertSame(ACCESSO, new GestioneCaposalaService(repository).ottieniCodice(ANNA, LUNEDI, Servizio.CENA));
    }

    @Test
    void nonRichiedeCodiciSenzaDipendenteOSenzaServizioCompleto() {
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non aprire connessioni reali");
        }) {
            @Override
            public AccessoServizioCaposala ottieniOCreaAccesso(int id, LocalDate giorno, Servizio servizio) {
                throw new AssertionError("Il repository non deve essere chiamato");
            }
        };
        var servizio = new GestioneCaposalaService(repository);
        var titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(IllegalArgumentException.class, () -> servizio.ottieniCodice(null, LUNEDI, Servizio.CENA));
        assertThrows(IllegalArgumentException.class, () -> servizio.ottieniCodice(titolare, LUNEDI, Servizio.CENA));
        assertThrows(NullPointerException.class, () -> servizio.ottieniCodice(ANNA, null, Servizio.CENA));
        assertThrows(NullPointerException.class, () -> servizio.ottieniCodice(ANNA, LUNEDI, null));
    }

    @Test
    void unErroreDiSalvataggioNonDiventaUnCodiceDiSuccesso() {
        SQLException errore = new SQLException("Salvataggio fallito");
        var repository = new GestioneCaposalaRepository(() -> {
            throw new AssertionError("Non aprire connessioni reali");
        }) {
            @Override
            public AccessoServizioCaposala ottieniOCreaAccesso(int id, LocalDate giorno, Servizio servizio)
                    throws SQLException {
                throw errore;
            }
        };
        assertSame(errore, assertThrows(SQLException.class,
                () -> new GestioneCaposalaService(repository).ottieniCodice(ANNA, LUNEDI, Servizio.CENA)));
    }

    private Turno turno(LocalDate giorno, Servizio servizio, int id) {
        var inizio = giorno.atTime(servizio == Servizio.CENA ? 18 : 11, 30);
        var fine = servizio == Servizio.CENA ? giorno.plusDays(1).atTime(0, 30) : giorno.atTime(16, 0);
        return new Turno(servizio, Ruolo.CAMERIERE, inizio, fine, 1,
                List.of(new AssegnazioneTurno(id, inizio, fine)));
    }

    private PianoSettimanale piano(boolean confermato, int caposalaId, int assegnatoId) {
        return new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI, Servizio.CENA, assegnatoId)),
                List.of(new AssegnazioneCaposala(LUNEDI, Servizio.CENA, caposalaId, confermato)));
    }

    @Test
    void autorizzaIlDipendenteConIlSuoCodiceEIncaricoConfermato() {
        assertSame(ACCESSO, service.verificaAccesso(ANNA, "  ABC123\t", ACCESSO, piano(true, 5, 5)));
    }

    @Test
    void rifiutaSessioneAssenteETitolare() {
        var titolare = new Utente(1, "titolare", TipoUtente.TITOLARE, null, "Titolare", false);
        for (Utente utente : new Utente[]{null, titolare}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.verificaAccesso(utente, "ABC123", ACCESSO, piano(true, 5, 5)));
        }
    }

    @Test
    void rifiutaCodiceMancanteErratoOAccessoNonTrovato() {
        for (String codice : new String[]{null, "", " \t ", "ALTRO", "abc123"}) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.verificaAccesso(ANNA, codice, ACCESSO, piano(true, 5, 5)));
        }
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaAccesso(ANNA, "ABC123", null, piano(true, 5, 5)));
    }

    @Test
    void conoscereIlCodiceDiUnCollegaNonPermetteDiEntrare() {
        // Anche se l'ID account coincide con l'ID di Anna, conta dipendenteId=6.
        var collega = new Utente(5, "collega", TipoUtente.DIPENDENTE, 6, "Collega", false);
        var errore = assertThrows(IllegalArgumentException.class,
                () -> service.verificaAccesso(collega, "ABC123", ACCESSO, piano(true, 5, 5)));
        var inesistente = assertThrows(IllegalArgumentException.class,
                () -> service.verificaAccesso(ANNA, "ABC123", null, piano(true, 5, 5)));
        assertEquals(inesistente.getMessage(), errore.getMessage());
    }

    @Test
    void rifiutaPianoMancante() {
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaAccesso(ANNA, "ABC123", ACCESSO, null));
    }

    @Test
    void rifiutaIncaricoNonConfermatoRimossoOSostituito() {
        var senzaIncarico = new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI, Servizio.CENA, 5)));
        for (var piano : List.of(piano(false, 5, 5), senzaIncarico, piano(true, 6, 5))) {
            assertThrows(IllegalArgumentException.class,
                    () -> service.verificaAccesso(ANNA, "ABC123", ACCESSO, piano));
        }
    }

    @Test
    void incaricoResiduoNonBastaSeIlDipendenteNonLavoraPiuNelServizio() {
        assertThrows(IllegalArgumentException.class,
                () -> service.verificaAccesso(ANNA, "ABC123", ACCESSO, piano(true, 5, 6)));
    }

    @Test
    void pranzoEDateDiverseNonSostituisconoLaPresenzaAllaCenaRichiesta() {
        // Conserviamo apposta l'incarico per la cena: deve fallire la presenza.
        for (Turno altro : List.of(turno(LUNEDI, Servizio.PRANZO, 5),
                turno(LUNEDI.plusDays(1), Servizio.CENA, 5))) {
            var piano = new PianoSettimanale(LUNEDI, List.of(altro),
                    List.of(new AssegnazioneCaposala(LUNEDI, Servizio.CENA, 5)));
            assertThrows(IllegalArgumentException.class,
                    () -> service.verificaAccesso(ANNA, "ABC123", ACCESSO, piano));
        }
    }

    @Test
    void incaricoDiUnAltroServizioOGiornoNonAutorizzaLaCenaRichiesta() {
        for (var altro : List.of(new AssegnazioneCaposala(LUNEDI, Servizio.PRANZO, 5),
                new AssegnazioneCaposala(LUNEDI.plusDays(1), Servizio.CENA, 5))) {
            var piano = new PianoSettimanale(LUNEDI, List.of(turno(LUNEDI, Servizio.CENA, 5)), List.of(altro));
            assertThrows(IllegalArgumentException.class,
                    () -> service.verificaAccesso(ANNA, "ABC123", ACCESSO, piano));
        }
    }

    @Test
    void cenaDomenicaleRestaNelServizioDellaDomenicaPrimaDellaFine() {
        var domenica = LUNEDI.plusDays(6);
        var accesso = new AccessoServizioCaposala("DOM123", 5, domenica, Servizio.CENA);
        var piano = new PianoSettimanale(LUNEDI, List.of(turno(domenica, Servizio.CENA, 5)),
                List.of(new AssegnazioneCaposala(domenica, Servizio.CENA, 5)));
        assertSame(accesso, service.verificaAccesso(ANNA, "DOM123", accesso, piano));
    }

    @Test
    void ilContrattoAttualeNonRevocaDaSoloUnIncaricoConfermato() {
        // partTime descrive il contratto di oggi, non l'autorizzazione per questo servizio.
        assertSame(ACCESSO, service.verificaAccesso(ANNA.conPartTime(true),
                "ABC123", ACCESSO, piano(true, 5, 5)));
    }
}
