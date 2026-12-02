# Ferie e permessi - parte di Edoardo

## Branch e ordine di integrazione

1. `feature/edoardo-assenze-generatore`: modello comune, persistenza e lettura nel generatore.
2. `feature/edoardo-us10-ferie-permessi`: basato sul primo, invio e consultazione del dipendente.
3. `feature/edoardo-us11-valutazione`: basato su US10, valutazione del titolare e registrazione atomica dell'assenza.
4. `feature/edoardo-natale-assenze-modifica-piano`: filtro delle assenze e verifiche nella modifica manuale.
5. `feature/edoardo-gestione-richieste-pendenti`: modifica/eliminazione delle richieste in attesa e colori dello stato.

I branch sono dipendenti: integrare nell'ordine indicato. Nessuna modifica diretta a `main`.

## US10

Dal menu **Le mie richieste > Ferie e permessi**, ogni dipendente puo:
- richiedere ferie indicando il primo e l'ultimo giorno incluso;
- richiedere un permesso indicando data e ora di inizio/fine (anche su giorni diversi);
- inserire un motivo facoltativo di massimo 1000 caratteri;
- leggere le proprie richieste con stato e nota del titolare, aggiornando l'elenco.

L'ID del dipendente deriva dall'utente collegato. Menu e service controllano i permessi.
La conferma include l'ID salvato. Una richiesta appena inviata e `IN_ATTESA` e non crea assenze.
Il modello distingue le richieste dalle assenze effettive e non tratta documentazione medica.
Non sono introdotti conteggi di giorni residui, regole di preavviso o notifiche esterne, non specificati nelle storie fornite.

### Modifica, eliminazione e colori (estensione del 2 dicembre 2026)

Branch `feature/edoardo-gestione-richieste-pendenti`, basato su `feature/edoardo-natale-assenze-modifica-piano`.

- Selezionare una propria richiesta **In attesa** e premere **Modifica richiesta**: il modulo si riempie
  con descrizione e periodo salvati. **Salva modifiche** aggiorna la stessa richiesta; **Annulla modifica**
  torna al nuovo invio senza scrivere. Per i permessi si possono cambiare anche gli orari. Il tipo resta invariato.
- **Elimina richiesta** chiede conferma e rimuove soltanto la propria richiesta ancora in attesa.
- Approvate e rifiutate restano consultabili, senza azioni di modifica o eliminazione.
- Nella tabella del dipendente la cella dello stato e gialla per **In attesa**, rossa per **Rifiutata**,
  verde per **Approvata**. Il testo dello stato resta sempre visibile.

Il repository include ID, proprietario e stato `IN_ATTESA` nelle condizioni di UPDATE/DELETE.
Se il titolare valuta la richiesta dopo la lettura del dipendente ma prima della scrittura, l'operazione
non modifica la richiesta valutata ne l'eventuale assenza. Le validazioni di descrizione e periodo sono
le stesse dell'invio. Non servono nuove migrazioni.

Le due prove manuali del 5-8 ottobre 2026 (richieste 25 e 26) e la sola assenza collegata (16) sono state
rimosse dal database locale su richiesta dell'utente, con una transazione e verifica successiva.
La pulizia e stata un'operazione puntuale: non viene rieseguita dall'app o dalle migrazioni.

## US11

Dal menu **Richieste ferie e permessi > Valuta richieste**, il titolare seleziona una richiesta in attesa,
scrive una nota facoltativa e preme **Approva** oppure **Rifiuta**.
Il dipendente trova l'esito e la nota premendo **Aggiorna esiti** nella propria schermata.
I permessi sono controllati anche nei service, non soltanto nel menu.

`ValutazioneRichiesteService` apre una transazione e blocca la richiesta con `SELECT ... FOR UPDATE`.
Aggiorna esito, autore e data della valutazione. Solo se approvata registra l'assenza sulla stessa connessione.
Se una scrittura fallisce, il rollback annulla entrambe. Una richiesta gia valutata non puo essere valutata nuovamente.
Il rifiuto non registra assenze. Non vengono modificati i file o i flussi delle storie mediche e del caposala.

Il generatore legge le assenze ad ogni nuova generazione, anche nell'ottimizzazione dei posti scoperti.
I piani gia salvati e le bozze generate prima dell'approvazione non sono aggiornati automaticamente:
vanno rigenerati o verificati nella gestione manuale. L'integrazione successiva richiesta da Edoardo
e descritta in [verifica-natale-assenze.md](verifica-natale-assenze.md): segnala le assegnazioni in conflitto,
esclude gli assenti dai candidati e blocca il salvataggio manuale finche i conflitti non sono risolti.

## Installazione

I nuovi database eseguono automaticamente gli script aggiuntivi in `db/init`.
Per un database gia esistente applicare, nell'ordine:
- `db/migrations/06_assenze.sql`
- `db/migrations/07_richieste_assenza.sql`

Gli script sono rieseguibili e non richiedono cancellazioni. Non modificano le tabelle preesistenti.

## Verifica

`mvn test -DexcludedGroups=database` esegue test di permessi, validazione, isolamento delle richieste,
conferma JavaFX e integrazione delle assenze nel generatore.
Con MySQL configurato e migrazioni applicate:

```powershell
mvn test '-Dtest=RichiestaAssenzaDatabaseTest,ValutazioneRichiesteDatabaseTest,GestioneRichiesteDatabaseTest,DatabaseTest'
```

Le prove JDBC verificano persistenza, isolamento, approvazione/rifiuto, rollback dopo entrambe le scritture,
approvazioni concorrenti e percorso completo fino al generatore. Creano dati propri e li eliminano per ID.
Le prove di gestione verificano anche modifica/eliminazione, protezione delle richieste altrui o gia valutate,
approvazione tra lettura e scrittura, conferma di eliminazione e rendering effettivo dei tre colori in JavaFX.
Verifica completa eseguita il 2 dicembre 2026 con `mvn test`: 420 test, zero errori, zero fallimenti e zero saltati.
Per il contratto condiviso con Antonio e Valerio, vedere [integrazione-assenze.md](integrazione-assenze.md).
