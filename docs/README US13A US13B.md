# US13A e US13B — Sostituzioni e straordinari in emergenza

**Edoardo · 8 + 5 punti**
Il titolare può coprire un'assenza o un imprevisto su un piano già salvato. Il programma sceglie il sostituto e mostra come cambierà la sua settimana. La ricerca lascia invariato il piano fino alla conferma.

## Avvio con Docker Desktop e IntelliJ IDEA

1. In Docker Desktop avvia il servizio **db** del progetto TurnoGiusto e attendi che sia pronto. Se il container è già presente, usa quello. Il progetto usa MySQL 8.4 in Docker.
2. In IntelliJ apri il progetto Maven del branch e seleziona il JDK 21. Il modulo si chiama `turnogiusto`. Dopo l'importazione Maven, scegli una delle configurazioni in **Run**.

| Configurazione | Risultato |
|---|---|
| **TurnoGiusto US13** | Avvia JavaFX tramite `Launcher` e mostra la schermata di accesso. |
| **Test US13A US13B** | Esegue le 23 prove dedicate e le 18 prove di menu e autorizzazioni. |
| **Tutti i test (JUnit)** | Esegue l'intero pacchetto del progetto. |

Le configurazioni partono dalla cartella del progetto. Il file personale `.env` deve indicare la porta pubblicata da Docker Desktop, ad esempio `MYSQL_PORT=3307` per `127.0.0.1:3307 → 3306`. Le variabili d'ambiente di IntelliJ hanno precedenza sul file. Se il PC ha anche un server MySQL locale, controlla la porta prima di avviare i test.

## Prima installazione o aggiornamento del volume Docker

Se manca il container, avvialo dal terminale di IntelliJ nella cartella del progetto.

```powershell
docker compose up -d --wait
```

- **Volume nuovo**. Docker crea anche `sostituzione_turno` da [db/init/15_sostituzione_turno.sql](../db/init/15_sostituzione_turno.sql).
- **Volume esistente**. Parti dallo schema aggiornato allo Sprint 3. Se mancano le migrazioni fino alla 14, esegui prima `powershell -NoProfile -File db/aggiorna-schema.ps1`. Applica poi la [migrazione 15](../db/migrations/15_sostituzione_turno.sql) con il comando seguente. Lo script condiviso di aggiornamento si ferma alla 14.

```powershell
Get-Content -Raw -Encoding UTF8 db/migrations/15_sostituzione_turno.sql | docker compose exec -T db sh -c 'MYSQL_PWD=$MYSQL_PASSWORD mysql -u$MYSQL_USER $MYSQL_DATABASE'
```

La 15 crea una sola tabella se manca. Si può ripetere sullo stesso volume e conserva i dati già presenti. Con la tabella mancante il salvataggio fallisce e l'assegnazione originale rimane nel piano.

## Prova dall'interfaccia

1. Avvia **TurnoGiusto US13** in IntelliJ e accedi come **titolare**. Con i dati di prova usa `titolare` e `titolare123`.
2. Da **Turni → Genera piano settimanale** genera e salva una settimana futura. Per simulare un'assenza puoi anche approvare ferie o permessi dopo aver salvato il piano.
3. Apri **Turni → Sostituzioni**, scegli un giorno della settimana e premi **Carica piano**. Compaiono le assegnazioni che devono ancora iniziare. Le assenze registrate appaiono per prime, in rosso. Se l'imprevisto è appena avvenuto, puoi selezionare anche una persona *In programma*.
4. Seleziona l'assegnazione e premi **Trova sostituto**. Leggi il nome proposto, il monte ore di contratto e i minuti previsti prima e dopo il cambio.
5. Con una proposta ordinaria premi **Assegna e salva**. In emergenza il pulsante si abilita solo dopo aver spuntato l'autorizzazione per i minuti extra indicati. **Annulla proposta**, il cambio di riga e il cambio di data cancellano il consenso.
6. Ricarica la settimana in **Modifica piano settimanale** oppure accedi come dipendente e apri **I miei turni**. Il turno è passato al sostituto. Se usciva il caposala, riassegna separatamente l'incarico in **Modifica piano**.

Nelle finestre basse scorri la pagina per raggiungere la conferma. Se lo spazio in larghezza è limitato, puoi scorrere le colonne della tabella e i pulsanti di conferma si dispongono su due righe. Durante una ricerca o un salvataggio il messaggio indica che la verifica è in corso. I comandi si riattivano al termine per evitare richieste doppie.

![Il titolare vede l'assenza, il sostituto e le quattro ore da autorizzare](US13-sostituzioni.png)

## US13A — Come viene scelto il sostituto

Il programma controlla il ruolo, il contratto della settimana, le assenze effettive e la copertura dell'intera fascia per i part-time. Considera gli orari salvati, anche dopo mezzanotte. Esclude chi esce dal turno e chi ha sovrapposizioni.

Riusa US07 per le 11 ore di riposo, il divieto di pranzo e cena nello stesso giorno, il giorno libero settimanale, la quota part-time in sala e il monte ore. Legge anche la domenica precedente e il lunedì successivo per verificare i riposi ai confini della settimana.

L'ordine di scelta adottato è il seguente.

1. Prima chi resta entro il contratto.
2. Se serve lo straordinario, chi aggiunge meno minuti extra.
3. A parità di extra, chi ha meno minuti già pianificati. In caso di ulteriore parità prevale l'ID più basso per rendere la scelta ripetibile.

Se nessuno è idoneo anche considerando lo straordinario, la schermata mostra in rosso il messaggio «Nessun sostituto può coprire questo turno rispettando i vincoli contrattuali». La casella di autorizzazione resta nascosta e il piano rimane invariato. Se l'unico ostacolo è il monte ore settimanale, compare invece la proposta con i minuti extra da autorizzare.

La sostituzione riguarda un solo posto già occupato e copre l'intero turno. Per i posti scoperti si usa la modifica del piano.

## US13B — Come si calcola lo straordinario

In emergenza il titolare può autorizzare il superamento del solo monte ore. Tutti gli altri controlli restano attivi. Si registra soltanto l'aumento dell'eccedenza settimanale causato dalla sostituzione.

| Prima | Durata del turno | Limite | Dopo | Extra da autorizzare |
|---:|---:|---:|---:|---:|
| 13 h 30 min | 6 h 30 min | 20 h | 20 h | 0 min |
| 17 h 30 min | 6 h 30 min | 20 h | 24 h | 4 h |
| 21 h | 6 h 30 min | 20 h | 27 h 30 min | 6 h 30 min |

Nell'esempio della schermata il sostituto ha 17 ore e 30 minuti già pianificati. Della cena dalle 18:00 alle 00:30, le prime 2 ore e 30 minuti rientrano nel contratto. Il titolare autorizza le altre 4 ore e il registro salva **240 minuti**.

## Struttura a livelli

| Livello | Responsabilità |
|---|---|
| `model` | `PostoAssegnato` identifica il posto salvato. `PropostaSostituzione` calcola la durata e l'incremento dei minuti extra. |
| `repository` | `SostituzioneRepository` legge il piano, i contratti, le assenze e le fasce. Aggiorna una sola assegnazione e inserisce la decisione in `sostituzione_turno`. |
| `service` | `SostituzioneService` controlla il permesso, sceglie il candidato e gestisce la transazione. Riusa la copertura delle fasce di US06A e le regole di US07. |
| `ui` e `controller` | `MainController` apre `sostituzioni-view.fxml`. `SostituzioniController` esegue ricerca e salvataggio in background e blocca gli invii doppi. |

Alla conferma il service blocca il piano della settimana e ricalcola la proposta nella transazione. Se cambiano l'assegnazione, il candidato o le ore mostrate, occorre una nuova ricerca. Un errore annulla sia la modifica sia la registrazione. Festivi, altri turni e collegamenti dei certificati restano disponibili.

## Coordinamento con il gruppo

- **Antonio, US12 e US16**. La sostituzione disposta dal titolare ha un registro dedicato. Il servizio conserva gli incarichi di caposala. Prima di accettare uno scambio conviene verificare chi è ancora assegnato al posto.
- **Valerio, US14, US21, US18 e US19**. Il valore di `assegnazione_turno.dipendente_id` cambia sullo stesso ID di assegnazione. Le richieste aperte devono ricontrollare il dipendente. `sostituzione_turno.minuti_straordinario` indica i minuti autorizzati al momento della decisione. Il registro conserva anche decisioni superate da modifiche successive. Per il consuntivo serve verificare il lavoro effettivo ed evitare di sommare questi minuti alla durata del turno già assegnato.
- **Integrazione**. La migrazione 15 è riservata a queste storie. Coordinare le prossime numerazioni e le modifiche a menu, autorizzazioni e relativi test. Lo script di verifica tiene conto della tabella aggiunta in `db/init`.

## Test

Esegui **Test US13A US13B** dopo la preparazione del database. I test MySQL delle sostituzioni creano e rimuovono i propri dati. Riservano la settimana del 1° gennaio 2001 con un inserimento che fallisce se il piano esiste già.

Per ripetere le verifiche dal terminale di IntelliJ con il Maven Wrapper del progetto usa i comandi seguenti.

```powershell
.\mvnw.cmd "-Dtest=PropostaSostituzioneTest,SostituzioneServiceTest,SostituzioneDatabaseTest,SostituzioniControllerTest,AutorizzazioniTest,MainControllerPermessiTest" test
.\mvnw.cmd test
```

Le 23 nuove prove coprono modello, scelta ordinaria e di emergenza, riposi confinanti, fasce notturne, quota part-time, permessi, anteprime scadute e interfaccia JavaFX. Le prove MySQL controllano anche la rilettura da **I miei turni**, la conservazione dei festivi, la doppia conferma simultanea e il rollback dopo una scrittura.

I test JavaFX ridimensionano l'area della pagina da 1000×660 a 360×390 e poi la riportano alla dimensione iniziale. Verificano che i pulsanti e la casella di consenso restino raggiungibili. Un'altra prova tiene in attesa il servizio e controlla che JavaFX continui a elaborare eventi e che un doppio clic avvii una sola ricerca.
