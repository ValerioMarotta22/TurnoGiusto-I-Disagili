# Assenze condivise (Edoardo)

Branch base: `feature/edoardo-assenze-generatore`.

Livelli: `model.Assenza` -> `service.AssenzaService` -> `repository.AssenzaRepository` -> tabella `assenza`.
Il generatore legge soltanto assenze effettive e scarta i candidati anche nell'ottimizzazione della copertura.

## Contratto per Antonio e Valerio

- `Assenza(dipendenteId, inizio, fine, tipo, riferimentoId)` usa inizio incluso e fine esclusa, con date e ore locali come i turni.
- Per una giornata intera: mezzanotte del giorno iniziale fino alla mezzanotte successiva all'ultimo giorno incluso.
- `TipoAssenza`: `FERIE`, `PERMESSO`, `MALATTIA`. Il riferimento identifica la richiesta di origine; la coppia tipo/riferimento e unica.
- `AssenzaService.trovaNelPeriodo(inizio, fine)` e `trovaPerDipendente(id, inizio, fine)` restituiscono le assenze sovrapposte.
- Antonio puo chiamare `disponibile(id, inizio, fine)` per il servizio del caposala, insieme ai propri controlli su ruolo e contratto.
- Valerio puo chiamare `registra(connessione, assenza)` quando valida una malattia, usando la stessa transazione JDBC della validazione (`autoCommit=false`). Commit e rollback restano al service chiamante.
- La registrazione e un'API interna: autorizzazione e validazione della richiesta spettano al service della storia. Non chiamarla direttamente dalla UI.

US15, US17, US20 e US22 non sono implementate qui. I piani gia salvati non vengono riscritti.
Su richiesta successiva di Edoardo, il branch `feature/edoardo-natale-assenze-modifica-piano` collega anche
le assenze alla modifica manuale: filtro dei candidati, controllo dell'assegnazione e del salvataggio,
avvisi sui conflitti esistenti e sportello dei periodi. Vedere [verifica-natale-assenze.md](verifica-natale-assenze.md).
Per una nuova bozza, il generatore rilegge le assenze.

## Database

Per un nuovo database Docker viene eseguito automaticamente `db/init/06_assenze.sql`.
Su database esistente eseguire `db/migrations/06_assenze.sql` con il client MySQL, senza cancellare dati o volumi.
La migrazione crea soltanto una tabella aggiuntiva ed e rieseguibile.

## Verifica

`mvn test -DexcludedGroups=database` include i test di sovrapposizione, intervalli adiacenti, tutti i tipi di assenza e il turno domenicale oltre mezzanotte, anche durante l'ottimizzazione.
