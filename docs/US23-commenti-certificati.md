# US23: consultazione e commenti del caposala

## Comportamento implementato

Il codice personale apre un solo servizio (giorno e pranzo/cena). Ogni lettura
e scrittura verifica proprietario, incarico confermato, presenza nel servizio
e scadenza. La scadenza e la fine piu tarda delle righe di quel servizio.
Una conferma manuale del titolare resta valida anche se l'idoneita contrattuale
del caposala produce un avviso in US22.

Il caposala vede i certificati collegati al servizio e puo salvarne una copia PDF.
Il documento RIFIUTATO e escluso. Lo stato non compare nella schermata.
Consultare non obbliga a scrivere. Ogni commento aggiunge una riga immutabile:
autore, giorno/servizio, istante e testo (massimo 2000 caratteri).
Tutti i caposala autorizzati per i servizi del documento leggono tutte le note.
I certificati VALIDATO sono consultabili ma non commentabili.

Il repository blocca la riga del certificato con `SELECT ... FOR UPDATE`
prima di inserire il commento: rilegge lo stato corrente e non modifica mai
lo stato. Un UPDATE concorrente di US15 sulla stessa riga viene serializzato.
Se il commento ottiene il lock prima della validazione puo essere salvato;
se lo ottiene dopo, viene rifiutato. Il controllo JDBC simulato non sostituisce
una verifica della concorrenza sul motore MySQL.

## Collegamento persistente e migrazione

La migrazione `12_commenti_certificati.sql` aggiunge `certificato_servizio`
e `commento_certificato`. La 11 resta necessaria per i codici.
Gli script in `db/init` valgono per installazioni nuove. Per un database
esistente, `db/aggiorna-schema.ps1` prepara un backup e richiama le migrazioni;
non serve eliminare il volume Docker. La nuova migrazione deve essere applicata
prima di usare questa versione per inviare certificati o salvare piani.

US17 salva i collegamenti nella transazione di invio, anche per le proroghe.
PianoRepository li conserva prima di sostituire il piano e aggiunge quelli
del nuovo piano prima del commit. Non usa ID di piano/turno, che cambiano al
risalvataggio. Sostituire il dipendente malato non cancella il legame.
Il giorno del servizio e `DATE(turno.inizio)`, confrontato con gli estremi
inclusivi del certificato: una cena dopo mezzanotte resta del giorno iniziale.
La migrazione recupera soltanto legami ricostruibili dai piani ancora salvati;
non puo ricostruire assegnazioni gia cancellate prima dell'aggiornamento.

## Accordo da collegare a US15 (Valerio)

Il titolare deve ricevere gli INVIATO direttamente, senza aspettare DA_VALIDARE
o una nota US23. US17 continua a salvare INVIATO: US23 non esegue transizioni.
La vecchia colonna `nota_caposala` viene conservata per compatibilita e non e
sovrascritta dai nuovi commenti. I nuovi commenti si leggono da
`commento_certificato` per ID certificato, con autore e servizio.
La proroga e un certificato distinto con un proprio ID e propri commenti.
Il titolare deve validare lo specifico certificato aggiornandone `stato` a VALIDATO.
L'integrazione con l'elenco/validazione reali di US15 non e verificata qui.

La scheda Colleghi mostra gli altri dipendenti assegnati al servizio salvato,
con nome, ruolo del turno e orario. Usa lo stesso controllo del codice, senza
leggere contratti o contatti personali. La cena resta del giorno iniziale;
quando termina oltre mezzanotte la schermata indica anche la data finale.
Nei propri turni il codice si mostra e si copia direttamente nella riga
dell'incarico; cambiando settimana o aggiornando i turni i codici visualizzati
vengono cancellati e devono essere riletti.

## Verifiche

I test JDBC simulati e JavaFX non richiedono MySQL:

```powershell
.\mvnw.cmd -B "-DexcludedGroups=database" verify
```

`db/verifica-aggiornamento.sh` e predisposto per provare gli aggiornamenti su
schemi temporanei, compresa la conservazione di un commento, ma richiede MySQL.
In questo intervento non e stato eseguito e la migrazione 12 non e stata
applicata al database dell'applicazione.
