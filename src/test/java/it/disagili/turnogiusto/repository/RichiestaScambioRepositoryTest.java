package it.disagili.turnogiusto.repository;

import org.junit.jupiter.api.Test;
import it.disagili.turnogiusto.model.*;
import it.disagili.turnogiusto.service.ApprovazioneScambioService;
import it.disagili.turnogiusto.service.VerificaScambioService;
import java.time.LocalDate;
import java.lang.reflect.Proxy;
import java.sql.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Simula JDBC per provare la transazione senza aprire MySQL. */
class RichiestaScambioRepositoryTest {
    private static final LocalDate GIORNO = LocalDate.of(2027, 1, 11);
    private static final RiferimentoTurno A = new RiferimentoTurno(Servizio.CENA, Ruolo.CAMERIERE,
            GIORNO.atTime(18, 0), GIORNO.plusDays(1).atTime(0, 30));
    private static final RiferimentoTurno B = new RiferimentoTurno(Servizio.PRANZO, Ruolo.CAMERIERE,
            GIORNO.plusDays(2).atTime(11, 30), GIORNO.plusDays(2).atTime(16, 0));
    private static final Utente CAPO = new Utente(42, "anna", TipoUtente.DIPENDENTE, 9, "Anna", false);

    private static RichiestaScambio proposta(int da, RiferimentoTurno primo, int a, RiferimentoTurno secondo) {
        return new RichiestaScambio(null, da, a, primo, secondo, StatoScambio.IN_ATTESA_COLLEGA,
                GIORNO.minusDays(1).atTime(9, 0), "Impegno", null, null, null);
    }

    private static Map<Object, Object> riga(String stato) {
        Map<Object, Object> r = new HashMap<>();
        r.put("id", 17);
        r.put("richiedente_id", 5);
        r.put("destinatario_id", 8);
        r.put("primo", "Luca Rossi");
        r.put("secondo", "Eva Moro");
        r.put("stato", stato);
        r.put("posto_perso", false);
        r.put("doppio_posto", false);
        r.put("coinvolge_capo", stato.equals("IN_ATTESA_TITOLARE"));
        r.put("data_richiesta", GIORNO.minusDays(1).atTime(9, 0));
        Map.of("richiedente", A, "destinatario", B).forEach((parte, turno) -> {
            r.put("servizio_" + parte, turno.servizio().name());
            r.put("ruolo_" + parte, turno.ruolo().name());
            r.put("inizio_" + parte, turno.inizio());
            r.put("fine_" + parte, turno.fine());
        });
        return r;
    }

    // Risposte JDBC in sequenza. I test attraversano i repository veri e controllano
    // i parametri inviati, senza pretendere di verificare i blocchi di InnoDB.
    private static class Jdbc {
        final Queue<List<Map<Object, Object>>> risposte = new ArrayDeque<>();
        final List<String> sql = new ArrayList<>();
        final List<Map<Integer, Object>> parametri = new ArrayList<>();
        boolean autoCommit;
        int aperture, scritture, guastoAllaScrittura;
        int righeAggiornate = 1;
        boolean rollback, commit;
        final RichiestaScambioRepository repo = new RichiestaScambioRepository(this::apri,
                java.time.Clock.fixed(GIORNO.atStartOfDay().toInstant(java.time.ZoneOffset.UTC), java.time.ZoneOffset.UTC));
        final ApprovazioneScambioService service = servizioAlle(12);

        ApprovazioneScambioService servizioAlle(int ora) {
            var zona = java.time.ZoneId.of("Europe/Rome");
            var orologio = java.time.Clock.fixed(GIORNO.atTime(ora, 0).atZone(zona).toInstant(), zona);
            return new ApprovazioneScambioService(new VerificaScambioService(), repo, orologio);
        }

        private static <T> T simula(Class<T> tipo, java.lang.reflect.InvocationHandler h) {
            return tipo.cast(Proxy.newProxyInstance(tipo.getClassLoader(), new Class<?>[]{tipo}, h));
        }

        Connection apri() {
            aperture++;
            commit = rollback = false;
            return simula(Connection.class, (p, m, args) -> switch (m.getName()) {
                case "prepareStatement" -> statement((String) args[0]);
                case "getAutoCommit" -> autoCommit;
                case "commit" -> { commit = true; yield null; }
                case "rollback" -> { rollback = true; yield null; }
                case "setTransactionIsolation", "setAutoCommit", "close" -> null;
                default -> throw new AssertionError(m);
            });
        }

        PreparedStatement statement(String testo) {
            if (testo.contains(" AS conflitto") || testo.startsWith("SELECT id FROM dipendente")) {
                return simula(PreparedStatement.class, (p, m, args) -> switch (m.getName()) {
                    case "setObject", "setInt", "close" -> null;
                    case "executeQuery" -> risultato(testo.contains(" AS conflitto")
                            ? List.of() : List.of(Map.of(1, 1)));
                    default -> throw new AssertionError(m);
                });
            }
            sql.add(testo);
            var valori = new HashMap<Integer, Object>();
            parametri.add(valori);
            return simula(PreparedStatement.class, (p, m, args) -> switch (m.getName()) {
                case "setInt", "setString", "setObject", "setBoolean" -> valori.put((int) args[0], args[1]);
                case "executeQuery", "getGeneratedKeys" -> risultato(risposte.remove());
                case "executeUpdate" -> {
                    if (++scritture == guastoAllaScrittura) throw new SQLException("Guasto simulato");
                    yield righeAggiornate;
                }
                case "close" -> null;
                default -> throw new AssertionError(m);
            });
        }

        ResultSet risultato(List<Map<Object, Object>> righe) {
            var indice = new java.util.concurrent.atomic.AtomicInteger(-1);
            return simula(ResultSet.class, (p, m, args) -> switch (m.getName()) {
                case "next" -> indice.incrementAndGet() < righe.size();
                case "getInt", "getString", "getObject", "getBoolean", "getBigDecimal" ->
                        righe.get(indice.get()).get(args[0]);
                case "wasNull" -> false; // Le righe di turno simulate hanno tutte un assegnato.
                case "close" -> null;
                default -> throw new AssertionError(m);
            });
        }

        void accesso() {
            risposte.add(List.of(Map.of("codice", "ABC", "dipendente_id", 9, "giorno", GIORNO, "servizio", "CENA")));
        }

        void postiPresenti() {
            risposte.add(List.of(Map.of(1, 20, "caposala", true)));
            risposte.add(List.of(Map.of(1, 21, "caposala", false)));
        }
    }

    private static Map<Object, Object> posto(RiferimentoTurno turno, int dipendente) {
        return Map.of("inizio_settimana", GIORNO, "inizio", turno.inizio(), "fine", turno.fine(),
                "servizio", turno.servizio().name(), "ruolo", turno.ruolo().name(),
                "posti_richiesti", 2, "dipendente_id", dipendente);
    }

    // US23 ha già restituito il codice. Simuliamo le successive letture della stessa transazione.
    private static RichiestaScambio preparaLetture(Jdbc db, int capoPranzo) {
        return preparaLetture(db, capoPranzo, List.of());
    }

    private static RichiestaScambio preparaLetture(Jdbc db, int capoPranzo, List<Map<Object, Object>> contratti) {
        var invio = LocalDate.of(2020, 1, 1).atStartOfDay();
        var r = riga("IN_ATTESA_CAPOSALA");
        r.put("data_richiesta", invio);
        db.risposte.add(List.of(r)); // Verifica puntuale prima della lettura del piano.
        db.risposte.add(List.of(r));
        db.risposte.add(List.of(posto(A, 5), posto(A, 9), posto(B, 8), posto(B, 10)));
        db.risposte.add(List.of(
                Map.of("giorno", GIORNO, "servizio", "CENA", "dipendente_id", 9, "confermato", true),
                Map.of("giorno", B.inizio().toLocalDate(), "servizio", "PRANZO",
                        "dipendente_id", capoPranzo, "confermato", true)));
        db.risposte.add(contratti);
        db.risposte.add(List.of());
        return new RichiestaScambio(17, 5, 8, A, B, StatoScambio.IN_ATTESA_CAPOSALA,
                invio, null, null, null, null);
    }

    // L'8 riceve la cena di 6h30 al posto del pranzo di 4h30. Con un contratto
    // di 6 ore il verificatore US07 reale deve chiedere la conferma.
    private static void lettureApprovazione(Jdbc db, int oreOtto) {
        db.accesso();
        List<Map<Object, Object>> contratti = new ArrayList<>();
        for (int id : List.of(5, 8, 9, 10)) {
            int ore = id == 8 ? oreOtto : 40;
            contratti.add(Map.of("id", id, "nome", "Nome", "cognome", "Persona " + id,
                    "ruolo", "CAMERIERE", "contratto", id, "tipo", ore == 40 ? "FULL_TIME" : "PART_TIME",
                    "ore_settimanali", ore, "costo_orario", java.math.BigDecimal.TEN, "data_inizio", GIORNO));
        }
        preparaLetture(db, 10, contratti);
    }

    @Test void anteprimaSenzaScritturePoiDueTurniEDecisioneInUnaTransazione() throws SQLException {
        var db = new Jdbc();
        lettureApprovazione(db, 40);
        var vista = db.service.apriCaposala(CAPO, "ABC", 17);
        assertTrue(vista.avvisi().isEmpty());
        assertEquals(0, db.scritture);
        lettureApprovazione(db, 40);
        db.service.approvaCaposala(CAPO, "ABC", vista, false);
        assertEquals(2, db.aperture); // Una per leggere, una per confermare.
        assertTrue(db.commit);
        var aggiornamenti = new ArrayList<Map<Integer, Object>>();
        for (int i = 0; i < db.sql.size(); i++) {
            if (db.sql.get(i).contains("UPDATE assegnazione_turno")) aggiornamenti.add(db.parametri.get(i));
            assertFalse(db.sql.get(i).contains("UPDATE assegnazione_caposala"));
        }
        assertEquals(2, aggiornamenti.size());
        assertEquals(8, aggiornamenti.getFirst().get(1));
        assertEquals(A.inizio(), aggiornamenti.getFirst().get(5));
        assertEquals(5, aggiornamenti.getLast().get(1));
        assertEquals(B.inizio(), aggiornamenti.getLast().get(5));
        assertEquals("APPROVATO", db.parametri.getLast().get(1));
        assertEquals(42, db.parametri.getLast().get(2));
        assertEquals("IN_ATTESA_CAPOSALA", db.parametri.getLast().get(7));
    }

    @Test void avvisoRealeRichiedeConfermaEVieneRegistrato() throws SQLException {
        var db = new Jdbc();
        lettureApprovazione(db, 6);
        var vista = db.service.apriCaposala(CAPO, "ABC", 17);
        assertTrue(vista.avvisi().stream().anyMatch(a -> a.contains("6 ore e 30 minuti")));
        lettureApprovazione(db, 6);
        assertThrows(IllegalStateException.class, () -> db.service.approvaCaposala(CAPO, "ABC", vista, false));
        assertTrue(db.rollback);
        assertEquals(0, db.scritture);
        lettureApprovazione(db, 6);
        db.service.approvaCaposala(CAPO, "ABC", vista, true);
        assertTrue(db.commit);
        assertEquals(String.join("\n", vista.avvisi()), db.parametri.getLast().get(5));
    }

    @Test void unaConfermaNonCopreAvvisiComparsiDopoLAnteprima() throws SQLException {
        var db = new Jdbc();
        lettureApprovazione(db, 40);
        var vista = db.service.apriCaposala(CAPO, "ABC", 17);
        lettureApprovazione(db, 6);
        assertThrows(IllegalStateException.class, () -> db.service.approvaCaposala(CAPO, "ABC", vista, true));
        assertEquals(0, db.scritture);
        assertTrue(db.rollback);
    }

    @Test void revocaDopoAnteprimaBloccaAncheApprovazioneForzata() throws SQLException {
        var db = new Jdbc();
        lettureApprovazione(db, 40);
        var vista = db.service.apriCaposala(CAPO, "ABC", 17);
        db.risposte.add(List.of());
        assertThrows(SecurityException.class, () -> db.service.approvaCaposala(CAPO, "ABC", vista, true));
        assertEquals(0, db.scritture);
    }

    @Test void alloScoccareDelTurnoNonSiPuoPiuApprovare() throws SQLException {
        var db = new Jdbc();
        lettureApprovazione(db, 40);
        var vista = db.service.apriCaposala(CAPO, "ABC", 17);
        lettureApprovazione(db, 40);
        assertThrows(IllegalStateException.class, () -> db.servizioAlle(18).approvaCaposala(CAPO, "ABC", vista, true));
        assertEquals(1, db.scritture);
        assertTrue(db.commit);
        assertEquals("SCADUTO", db.parametri.getLast().get(1));
        assertFalse(db.sql.stream().anyMatch(s -> s.contains("UPDATE assegnazione_turno")));
    }

    @Test void guastoAlSecondoTurnoOAllaDecisioneAnnullaTutto() throws SQLException {
        // La prima e la quarta scrittura aggiornano i collegamenti ai certificati.
        for (int guasto : List.of(3, 5)) {
            var db = new Jdbc();
            lettureApprovazione(db, 40);
            var vista = db.service.apriCaposala(CAPO, "ABC", 17);
            lettureApprovazione(db, 40);
            db.guastoAllaScrittura = guasto;
            assertThrows(SQLException.class, () -> db.service.approvaCaposala(CAPO, "ABC", vista, false));
            assertTrue(db.rollback);
            assertFalse(db.commit);
        }
    }

    @Test void rifiutoDelCaposalaScriveSoloLaDecisioneConIdAccount() throws SQLException {
        var db = new Jdbc();
        db.accesso();
        var vista = preparaLetture(db, 10);
        db.service.rifiutaCaposala(CAPO, "ABC", vista, "  Copertura insufficiente  ");
        assertTrue(db.commit);
        assertEquals(1, db.aperture);
        assertEquals(1, db.scritture);
        assertTrue(db.sql.getLast().contains("UPDATE richiesta_scambio"));
        var valori = db.parametri.getLast();
        assertEquals("RIFIUTATO", valori.get(1));
        assertEquals(42, valori.get(2));
        assertEquals("Copertura insufficiente", valori.get(4));
        assertNull(valori.get(5));
        assertEquals("IN_ATTESA_CAPOSALA", valori.get(7));
    }

    @Test void revocaDellIncaricoBloccaIlRifiutoPrimaDiLeggereLoScambio() {
        var db = new Jdbc();
        db.risposte.add(List.of());
        var vista = preparaLetture(db, 10);
        assertThrows(SecurityException.class, () -> db.service.rifiutaCaposala(CAPO, "ABC", vista, "Motivo"));
        assertEquals(1, db.sql.size());
        assertTrue(db.rollback);
        assertEquals(0, db.scritture);
    }

    @Test void codiceDiUnAltroServizioNonConsenteIlRifiuto() {
        var db = new Jdbc();
        db.risposte.add(List.of(Map.of("codice", "ABC", "dipendente_id", 9, "giorno", GIORNO, "servizio", "PRANZO")));
        var vista = preparaLetture(db, 10);
        assertThrows(SecurityException.class, () -> db.service.rifiutaCaposala(CAPO, "ABC", vista, "Motivo"));
        assertTrue(db.rollback);
        assertEquals(0, db.scritture);
    }

    @Test void seIlDestinatarioDiventaCaposalaLaDecisioneNonCompetePiuAlCollega() {
        var db = new Jdbc();
        db.accesso();
        var vista = preparaLetture(db, 8);
        var errore = assertThrows(IllegalStateException.class,
                () -> db.service.rifiutaCaposala(CAPO, "ABC", vista, "Motivo"));
        assertTrue(errore.getMessage().contains("titolare"));
        assertTrue(db.rollback);
        assertEquals(0, db.scritture);
    }

    @Test void senzaMotivazioneIlRifiutoNonVieneSalvato() {
        var db = new Jdbc();
        db.accesso();
        var vista = preparaLetture(db, 10);
        assertThrows(IllegalArgumentException.class, () -> db.service.rifiutaCaposala(CAPO, "ABC", vista, "  "));
        assertTrue(db.rollback);
        assertEquals(0, db.scritture);
    }

    @Test void ilCaposalaNonPuoRifiutareUnoScambioProprio() {
        var db = new Jdbc();
        var autore = new Utente(43, "luca", TipoUtente.DIPENDENTE, 5, "Luca", false);
        db.risposte.add(List.of(Map.of("codice", "ABC", "dipendente_id", 5, "giorno", GIORNO, "servizio", "CENA")));
        var vista = preparaLetture(db, 10);
        assertThrows(SecurityException.class, () -> db.service.rifiutaCaposala(autore, "ABC", vista, "Motivo"));
        assertEquals(0, db.scritture);
    }

    @Test void unaRichiestaModificataDopoLaLetturaNonSiPuoRifiutare() {
        var db = new Jdbc();
        db.accesso();
        var r = preparaLetture(db, 10);
        var vista = new RichiestaScambio(17, 5, 8, A, B, r.stato(), r.dataRichiesta(),
                "Vecchia motivazione", null, null, null);
        assertThrows(IllegalStateException.class, () -> db.service.rifiutaCaposala(CAPO, "ABC", vista, "Motivo"));
        assertTrue(db.rollback);
        assertEquals(0, db.scritture);
    }

    private RichiestaScambio decisione(StatoScambio stato) {
        return new RichiestaScambio(17, 5, 8, A, B, stato, GIORNO.minusDays(1).atTime(9, 0),
                "Impegno", 42, GIORNO.atTime(8, 0), stato == StatoScambio.RIFIUTATO ? "Copertura" : null);
    }

    @Test void approvazioneCaposalaConservaAvvisiEControllaLoStatoDiPartenza() throws SQLException {
        var db = new Jdbc();
        db.repo.decidiCaposala(db.apri(), decisione(StatoScambio.APPROVATO), List.of("Riposo", "Ore"));
        var valori = db.parametri.getFirst();
        assertEquals("APPROVATO", valori.get(1));
        assertEquals(42, valori.get(2));
        assertEquals(GIORNO.atTime(8, 0), valori.get(3));
        assertNull(valori.get(4));
        assertEquals("Riposo\nOre", valori.get(5));
        assertEquals(17, valori.get(6));
        assertEquals("IN_ATTESA_CAPOSALA", valori.get(7));
    }

    @Test void rifiutoTitolareConservaMotivoESiLimitaAllaPropriaCoda() throws SQLException {
        var db = new Jdbc();
        db.repo.decidi(db.apri(), decisione(StatoScambio.RIFIUTATO), List.of());
        var valori = db.parametri.getFirst();
        assertEquals("RIFIUTATO", valori.get(1));
        assertEquals("Copertura", valori.get(4));
        assertNull(valori.get(5));
        assertEquals("IN_ATTESA_TITOLARE", valori.get(7));
    }

    @Test void seLoStatoECambiatoZeroRigheAggiornateCausanoRollback() {
        var db = new Jdbc();
        db.righeAggiornate = 0;
        assertThrows(IllegalStateException.class, () -> db.repo.transazione(c -> {
            db.repo.decidiCaposala(c, decisione(StatoScambio.APPROVATO), List.of());
            return null;
        }));
        assertTrue(db.rollback);
        assertFalse(db.commit);
    }

    @Test void unaPropostaNonEUnaDecisioneDefinitiva() {
        var db = new Jdbc();
        assertThrows(IllegalArgumentException.class, () ->
                db.repo.decidiCaposala(db.apri(), proposta(5, A, 8, B), List.of()));
        assertTrue(db.sql.isEmpty());
    }

    @Test void ogniPercorsoCaricaSoloLeRichiesteNelProprioStato() throws SQLException {
        for (boolean caposala : List.of(true, false)) {
            var db = new Jdbc();
            var stato = caposala ? StatoScambio.IN_ATTESA_CAPOSALA : StatoScambio.IN_ATTESA_TITOLARE;
            db.risposte.add(List.of(riga(stato.name())));
            // Qui isoliamo la lettura dello stato. Turni, incarichi, contratti e assenze sono vuoti.
            for (int i = 0; i < 4; i++) db.risposte.add(List.of());
            var dati = db.repo.transazione(c -> caposala ? db.repo.caricaCaposala(c, 17) : db.repo.carica(c, 17));
            assertEquals(stato, dati.richiesta().stato());
            assertTrue(db.sql.getFirst().contains("FOR UPDATE"));
            assertEquals(17, db.parametri.getFirst().get(1));
        }
    }

    @Test void statoErratoInterrompeLaLetturaPrimaDiCaricareIlPiano() {
        for (boolean caposala : List.of(true, false)) {
            var db = new Jdbc();
            db.risposte.add(List.of(riga(caposala ? "IN_ATTESA_TITOLARE" : "IN_ATTESA_CAPOSALA")));
            assertThrows(IllegalStateException.class, () -> db.repo.transazione(c ->
                    caposala ? db.repo.caricaCaposala(c, 17) : db.repo.carica(c, 17)));
            assertEquals(1, db.sql.size());
            assertEquals(0, db.scritture);
        }
    }

    @Test void accessoUS23EListaUsanoLaStessaConnessioneEIlGiornoDellaCena() throws SQLException {
        var db = new Jdbc();
        db.accesso();
        var altro = riga("IN_ATTESA_CAPOSALA");
        altro.put("servizio_richiedente", "PRANZO");
        var propria = riga("IN_ATTESA_CAPOSALA");
        propria.put("destinatario_id", 9);
        db.risposte.add(List.of());
        db.risposte.add(List.of(riga("IN_ATTESA_CAPOSALA"), altro, propria, riga("IN_ATTESA_TITOLARE")));
        var voci = db.service.inAttesaCaposala(CAPO, " ABC ");
        assertEquals(1, db.aperture);
        assertEquals("ABC", db.parametri.get(0).get(1));
        assertEquals(9, db.parametri.get(0).get(2)); // ID dipendente, non ID account 42
        assertEquals(Map.of(1, "CENA", 2, GIORNO.atStartOfDay(), 3, GIORNO.plusDays(1).atStartOfDay(),
                4, 9, 5, 9), db.parametri.get(2));
        assertEquals(1, voci.size());
        assertEquals("Luca Rossi", voci.getFirst().richiedente());
        assertEquals("Eva Moro", voci.getFirst().destinatario());
        assertEquals(0, db.scritture);
    }

    @Test void ilDettaglioRicontrollaIlCodiceAncheDopoUnaLetturaValida() throws SQLException {
        var db = new Jdbc();
        db.accesso();
        db.risposte.add(List.of());
        db.risposte.add(List.of(riga("IN_ATTESA_CAPOSALA")));
        assertEquals(17, db.service.dettaglioCaposala(CAPO, "ABC", 17).richiesta().id());
        db.risposte.add(List.of()); // Incarico revocato o servizio terminato.
        assertThrows(SecurityException.class, () -> db.service.dettaglioCaposala(CAPO, "ABC", 17));
        assertEquals(4, db.sql.size()); // Nessuna seconda lettura degli scambi dopo la revoca.
    }

    @Test void idDiUnAltraRichiestaNonConsenteDiUscireDalServizio() {
        var db = new Jdbc();
        db.accesso();
        db.risposte.add(List.of());
        db.risposte.add(List.of(riga("IN_ATTESA_CAPOSALA")));
        assertThrows(SecurityException.class, () -> db.service.dettaglioCaposala(CAPO, "ABC", 18));
    }

    @Test void sessioneMancanteTitolareECodiceVuotoNonApronoConnessioni() {
        var db = new Jdbc();
        var titolare = new Utente(1, "t", TipoUtente.TITOLARE, null, "Titolare", false);
        assertThrows(SecurityException.class, () -> db.service.inAttesaCaposala(null, "ABC"));
        assertThrows(SecurityException.class, () -> db.service.inAttesaCaposala(titolare, "ABC"));
        assertThrows(IllegalArgumentException.class, () -> db.service.inAttesaCaposala(CAPO, "  "));
        assertEquals(0, db.aperture);
    }

    @Test void scadenzaInclusivaAncheSeIlPrimoTurnoEDelDestinatario() {
        var inversa = proposta(8, B, 5, A);
        assertFalse(inversa.scadutaIl(A.inizio().minusSeconds(1)));
        assertTrue(inversa.scadutaIl(A.inizio()));
        assertFalse(decisione(StatoScambio.APPROVATO).scadutaIl(B.fine()));
    }

    @Test void alRifiutoSuPianoModificatoRestaSoloLAnnullamentoAutomatico() {
        for (String causa : List.of("posto_perso", "doppio_posto")) {
            var db = new Jdbc();
            db.accesso();
            var r = riga("IN_ATTESA_CAPOSALA");
            r.put(causa, true);
            db.risposte.add(List.of(r));
            var vista = new RichiestaScambio(17, 5, 8, A, B, StatoScambio.IN_ATTESA_CAPOSALA,
                    GIORNO.minusDays(1).atTime(9, 0), null, null, null, null);
            var errore = assertThrows(IllegalStateException.class,
                    () -> db.service.rifiutaCaposala(CAPO, "ABC", vista, "Rifiuto"));
            assertTrue(errore.getMessage().contains("annullato"));
            assertTrue(db.commit);
            assertEquals(1, db.scritture);
            assertEquals("ANNULLATO", db.parametri.getLast().get(1));
            assertEquals(GIORNO.atTime(12, 0), db.parametri.getLast().get(2));
            assertNotEquals("Rifiuto", db.parametri.getLast().get(3));
        }
    }

    @Test void cambioIncaricoSpostaSoloScambiGiaAccettatiDalCollega() throws SQLException {
        var db = new Jdbc();
        var ordinaria = riga("IN_ATTESA_CAPOSALA");
        ordinaria.put("coinvolge_capo", true);
        var titolare = riga("IN_ATTESA_TITOLARE");
        titolare.put("id", 18);
        titolare.put("coinvolge_capo", false);
        var nuova = riga("IN_ATTESA_COLLEGA");
        nuova.put("id", 19);
        nuova.put("coinvolge_capo", true);
        db.risposte.add(List.of(ordinaria, titolare, nuova));
        db.risposte.add(List.of());
        db.repo.inAttesa(GIORNO.atTime(9, 0));
        assertEquals(2, db.scritture);
        assertEquals("IN_ATTESA_TITOLARE", db.parametri.get(1).get(1));
        assertEquals("IN_ATTESA_CAPOSALA", db.parametri.get(2).get(1));
        assertNull(db.parametri.get(1).get(2));
        assertTrue(db.commit);
    }

    @Test void postoLiberatoDaRichiestaSuperataConsenteNuovoInvio() throws SQLException {
        var db = new Jdbc();
        db.postiPresenti();
        var vecchia = riga("IN_ATTESA_COLLEGA");
        vecchia.put("posto_perso", true);
        db.risposte.add(List.of(vecchia));
        db.risposte.add(List.of(Map.of(1, 21)));
        int id = db.repo.transazione(c -> db.repo.inserisciSeLibera(c, proposta(5, A, 12, B)));
        assertEquals(21, id);
        assertEquals("ANNULLATO", db.parametri.get(3).get(1));
        assertTrue(db.commit);
    }

    @Test void bloccaLoStessoPostoAncheQuandoCambianoIlCollegaOIlVerso() {
        for (var r : List.of(proposta(5, A, 12, B), proposta(12, A, 8, B), proposta(8, B, 5, A))) {
            for (var stato : List.of("IN_ATTESA_COLLEGA", "IN_ATTESA_CAPOSALA", "IN_ATTESA_TITOLARE")) {
                var db = new Jdbc();
                db.postiPresenti();
                db.risposte.add(List.of(riga(stato)));
                assertThrows(IllegalStateException.class, () -> db.repo.inserisciSeLibera(db.apri(), r));
                assertEquals(0, db.scritture);
                assertEquals(3, db.sql.size());
                assertTrue(db.sql.stream().allMatch(sql -> sql.contains("FOR UPDATE")));
                assertEquals(Math.min(r.richiedenteId(), r.destinatarioId()), db.parametri.get(0).get(1));
            }
        }
    }

    @Test void stessiDipendentiSuAltriPostiConsentonoUnNuovoInvio() throws SQLException {
        var db = new Jdbc();
        db.postiPresenti();
        db.risposte.add(List.of(riga("IN_ATTESA_COLLEGA")));
        db.risposte.add(List.of(Map.of(1, 50)));
        int id = db.repo.transazione(c -> db.repo.inserisciSeLibera(c, proposta(8, A, 5, B)));
        assertEquals(50, id);
        assertEquals(1, db.scritture);
        assertEquals(8, db.parametri.get(3).get(1));
        assertEquals(A.inizio(), db.parametri.get(3).get(5));
        assertEquals(B.fine(), db.parametri.get(3).get(10));
        // Il destinatario 5 viene bloccato prima del richiedente 8.
        assertEquals(false, db.parametri.get(3).get(13));
        assertEquals(true, db.parametri.get(3).get(14));
    }

    @Test void nienteInvioSenzaTransazioneOSeIlPostoNonEsistePiu() {
        var db = new Jdbc();
        db.autoCommit = true;
        var nuova = proposta(5, A, 8, B);
        assertThrows(IllegalStateException.class, () -> db.repo.inserisciSeLibera(db.apri(), nuova));
        assertTrue(db.sql.isEmpty());
        db.autoCommit = false;
        db.risposte.add(List.of());
        assertThrows(IllegalStateException.class, () -> db.repo.inserisciSeLibera(db.apri(), nuova));
        assertEquals(0, db.scritture);
    }

    private final List<String> eventi = new ArrayList<>();
    private final Connection connessione = (Connection) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[]{Connection.class}, (proxy, metodo, argomenti) -> {
                eventi.add(metodo.getName());
                if (metodo.getName().equals("setAutoCommit")) assertEquals(false, argomenti[0]);
                return null;
            });
    private final RichiestaScambioRepository repository = new RichiestaScambioRepository(() -> connessione);

    @Test void commitSoloAllaFine() throws SQLException {
        repository.transazione(c -> {
            assertSame(connessione, c);
            eventi.add("decisione");
            return null;
        });
        assertEquals(List.of("setTransactionIsolation", "setAutoCommit", "decisione", "commit", "close"), eventi);
    }

    @Test void erroreSqlAnnullaTuttaLaTransazione() {
        assertThrows(SQLException.class, () -> repository.transazione(c -> {
            throw new SQLException("Errore di salvataggio");
        }));
        assertEquals(List.of("setTransactionIsolation", "setAutoCommit", "rollback", "close"), eventi);
    }

    @Test void ancheUnaSceltaNonPiuValidaAnnullaLaTransazione() {
        assertThrows(IllegalStateException.class, () -> repository.transazione(c -> {
            throw new IllegalStateException("Incarico cambiato");
        }));
        assertTrue(eventi.contains("rollback"));
        assertFalse(eventi.contains("commit"));
    }
}
