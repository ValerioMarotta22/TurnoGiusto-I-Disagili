# Ferie e permessi - parte di Edoardo

## Branch e ordine di integrazione

1. `feature/edoardo-assenze-generatore`: modello comune, persistenza e lettura nel generatore.
2. `feature/edoardo-us10-ferie-permessi`: basato sul primo, invio e consultazione del dipendente.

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

## Installazione

I nuovi database eseguono automaticamente gli script aggiuntivi in `db/init`.
Per un database gia esistente applicare, nell'ordine:
- `db/migrations/06_assenze.sql`
- `db/migrations/07_richieste_assenza.sql`

Gli script sono rieseguibili e non richiedono cancellazioni. Non modificano le tabelle preesistenti.

## Verifica

`mvn test -DexcludedGroups=database` esegue test di permessi, validazione, isolamento delle richieste,
conferma JavaFX e integrazione delle assenze nel generatore.
Per il contratto condiviso con Antonio e Valerio, vedere [integrazione-assenze.md](integrazione-assenze.md).
