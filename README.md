# TurnoGiusto-I-Disagili

Progetto sviluppato per il corso
di "Metodi e Sviluppo Agile".

## Descrizione
TurnoGiusto è un sistema per la gestione
dei turni lavorativi nella ristorazione.

## Funzionalità previste
- Gestione disponibilità dei dipendenti
- Pianificazione dei turni
- Richieste di scambio e sostituzione
- Gestione delle emergenze
- Reportistica per il titolare

## Metodologia
Il progetto segue il framework Scrum.

## Stato del progetto
Sprint 2 concluso (26 novembre).
- **Sprint 1:** dipendenti e contratti, disponibilità dei part-time, fabbisogno (US-01…US-05).
- **Sprint 2:** generazione automatica del piano settimanale (US-06A), modifica del piano (US-06B), controllo di regole e contratti (US-07); in più accesso con ruoli e «I miei turni» per i dipendenti (US-08) e limite dei part-time in sala (US-09).
- **Ultime funzioni aggiunte:** scambio di turno tra colleghi (US-14), ore lavorate (US-21), riepilogo mensile delle retribuzioni con ferie, permessi e straordinari (US-18) ed esportazione in Excel per il consulente del lavoro (US-19). Regole di calcolo e limiti: [README US14 US18 US19 US21](<docs/README US14 US18 US19 US21.md>).

Il percorso principale, da titolare:
1. **Turni > Genera piano settimanale**: scegliere il lunedì, spuntare i giorni festivi, *Genera bozza*, poi *Salva bozza* (salva il piano insieme ai festivi).
2. **Turni > Modifica piano settimanale**: caricare la stessa settimana; i festivi risultano già spuntati. Si possono sostituire persone e coprire i posti scoperti; sotto compaiono gli avvisi su regole violate e fabbisogno non coperto. Gli avvisi non bloccano il salvataggio: decide il titolare.

---

# Guida per il team

## 1. Cosa serve (una volta sola)
- **JDK 21** (Temurin) e **IntelliJ IDEA**
- **Docker Desktop**, deve essere *avviato* quando si lavora (per il database MySQL)
- **Git** e un account GitHub con accesso a questo repository
- Maven **non** serve installarlo: il progetto usa il Maven Wrapper (`mvnw`)

## 2. Primo avvio
1. In IntelliJ: *Clone Repository…* con l'URL del repository, poi *Trust Project*.
2. In `File > Project Structure > Project` controllare che l'SDK sia **21**.
3. Attendere che Maven scarichi le dipendenze. Se non parte: pannello Maven, icona *Reload All Maven Projects*.
4. Avviare il database. Dalla cartella del progetto (terminale di IntelliJ, `Alt+F12`):

```bash
docker compose up -d --wait
```

La prima volta scarica l'immagine di MySQL (qualche minuto).

5. Avviare l'applicazione: pannello Maven, `Plugins > javafx > javafx:run` (oppure da terminale PowerShell):

```bash
.\mvnw javafx:run
```

Si apre la schermata di **accesso** (vedi la sezione *Accesso e permessi*): per provare entra come `titolare` con la password `titolare123`. Poi si apre la finestra di TurnoGiusto con il menu in alto. Da **Fabbisogno > Fabbisogno di personale** si apre la schermata del fabbisogno: nella tabella devono comparire le righe di prova. Non avviare la classe con il pulsante Play standard di IntelliJ: JavaFX da solo non parte, usare sempre `javafx:run`.

6. Eseguire i test:

```bash
.\mvnw test
```

`DatabaseTest` e i test di integrazione US03/04 usano il MySQL dell'applicazione. Avvia Docker Desktop e `docker compose up -d --wait` prima di eseguirli. Per i comandi delle disponibilità, vedi [README US03 e US04](<docs/README us 03 04.md>).

## 3. Struttura del progetto
```
docker-compose.yml          database MySQL per lo sviluppo
.env.example                modello delle impostazioni personali (vedi sezione Database)
db/init/01_schema.sql       tabelle del database
db/init/02_seed.sql         dati di prova
pom.xml                     dipendenze e build (Maven)
src/main/java/it/disagili/turnogiusto/
    Launcher.java, HelloApplication.java    avvio dell'applicazione
    HelloController.java                    schermata di prova (da sostituire)
    model/                                  classi del dominio (già presenti)
    repository/                             accesso al database (per ora solo Database.java)
    service/                                operazioni che mettono insieme più cose (da creare quando servono)
    controller/                             controller JavaFX delle schermate (da creare)
src/main/resources/...                      file FXML delle schermate
src/test/java/...                           test JUnit 5
```

### Architettura del codice
Il codice è diviso in quattro livelli. Ognuno parla solo con quello sotto di sé:

```
controller  ->  service  ->  repository  ->  database
                  (tutti usano le classi di model)
```

| Livello | Cosa contiene | Cosa NON deve contenere |
|---|---|---|
| `model` | Le classi del dominio (`Dipendente`, `Contratto`, `Disponibilita`, `Fabbisogno`, le enum) con le loro regole di validazione (`valida()`). | SQL, JavaFX. |
| `repository` | Solo l'accesso al database (JDBC): una classe per tabella o gruppo di tabelle, ad esempio `DipendenteRepository` con `trovaTutti()`, `salva()`, `trovaPerId()`. | Regole di business, JavaFX. |
| `service` | Le operazioni che coinvolgono più repository o più regole: ad esempio cambiare un contratto (US-02) significa chiudere il vecchio e inserire il nuovo **in una sola transazione**. | SQL scritto a mano, JavaFX. |
| `controller` | I controller JavaFX: leggono i campi della schermata, chiamano il service (o il repository), mostrano i risultati e gli errori. | SQL, regole di business. |

Regole pratiche:
- **Il service si crea solo se serve.** Se una schermata deve solo leggere o salvare un dato semplice, il controller può chiamare direttamente il repository. Non si scrivono service vuoti "per ordine".
- **Ogni storia è una fetta completa**: chi prende una storia scrive repository, eventuale service, controller, FXML e test per quella storia.
- **Gli errori di validazione** arrivano dal `valida()` del model come elenco di messaggi: la schermata li mostra, non li riscrive.
- **Enum e database**: nel database si salva `name()` (ad esempio `AIUTO_CUOCO`), nella schermata si mostra `toString()` (ad esempio "Aiuto cuoco").
- **Il caposala non è un ruolo** ma un incarico assegnato a un cameriere full-time per un singolo turno (`Dipendente.puoEssereCaposala()`, storia US-22). Per questo non compare nell'enum `Ruolo` né nel database dei dipendenti.
- **Test**: `model` e `service` ospitano verifiche unitarie. I test di integrazione accedono a MySQL tramite la configurazione applicativa.

## 4. Database
- MySQL 8.4 in Docker. Database `turnogiusto`, utente `turnogiusto`, password `turnogiusto`: sono credenziali **solo di sviluppo**, valide soltanto sul proprio PC.
- Il database del progetto vive **dentro Docker**, non è il MySQL eventualmente installato in Windows.
- Porta di default: **3306**. Se è occupata (capita se sul PC c'è un MySQL installato in Windows; l'errore di `docker compose up` parla di "ports are not available"), copiare `.env.example` in `.env` e cambiare `MYSQL_PORT` (ad esempio 3307). Vale sia per Docker sia per l'applicazione, che legge la porta da quel file. Il file `.env` è personale e non viene caricato su Git.

### Comandi utili
Tutti da lanciare nella cartella del progetto.

```bash
docker compose ps
```
mostra se il database è acceso (deve essere *healthy*);

```bash
docker compose stop
```
```bash
docker compose start
```
spengono e riaccendono il database senza perdere i dati;

```bash
docker compose down -v
```
cancella il database **e i dati inseriti** (da rifare con `docker compose up -d --wait`).

### Guardare o provare i dati
Con un programma (DBeaver, MySQL Workbench, scheda Database di IntelliJ) creando una **nuova** connessione: host `localhost`, porta quella di `MYSQL_PORT` (3306 se non l'avete cambiata), database `turnogiusto`, utente e password `turnogiusto`. Oppure da terminale:

```bash
docker compose exec db mysql -uturnogiusto -pturnogiusto turnogiusto
```

### Modificare tabelle e dati di prova
- Le **tabelle** si modificano in `db/init/01_schema.sql`, i **dati di prova** in `db/init/02_seed.sql`. Poi si committa il file, così tutti ricevono le stesse modifiche.
- Gli script in `db/init` partono **solo alla prima creazione**. Su un database esistente applicare le migrazioni mancanti: non eliminare il volume per aggiornarlo (vedi sezione US22/US17 sotto).
- Le modifiche fatte da un programma esterno (DBeaver, Workbench...) **non sono condivise** con gli altri e spariscono al primo reset: la struttura va sempre scritta nei file `.sql`.
- Nel file dei dati gli ID sono scritti a mano: per aggiungere righe usare numeri nuovi e usare gli stessi numeri nelle tabelle collegate (`contratto`, `disponibilita`), altrimenti MySQL dà un errore di chiave esterna.
- Lo schema è allineato alle classi del pacchetto `model`: i valori degli ENUM del database sono i nomi delle enum Java (il test `DatabaseTest` controlla che coincidano). Se si aggiunge un valore a un'enum, va aggiunto anche allo schema, e viceversa.

### Aggiornare un database già esistente (migrazioni)
Per US16 eseguire il comando di aggiornamento qui sotto prima di inviare o consultare gli scambi.
La migrazione 17 aggiunge a `richiesta_scambio` gli incarichi dei due partecipanti al momento
dell'invio. I valori precedenti restano `NULL` perché il piano può essere cambiato.
US14 deve usare `RichiestaScambioRepository.inserisciSeLibera` per registrarli nella stessa transazione.

Chi ha creato il database prima di un aggiornamento di `db/init` non riceve le modifiche, perché gli script partono solo alla prima creazione. Due strade:
Per allineare le tabelle di Edoardo e Antonio **senza perdere i dati**, da PowerShell nella cartella del progetto:

```powershell
powershell -NoProfile -File db/aggiorna-schema.ps1
```

Il comando usa il servizio `db` del Compose e le sue credenziali, crea un backup in `.local-backups` (non versionato), carica solo le tabelle mancanti con gli SQL originali 05–09 e applica l'aggiornamento 10 di Antonio alle sole colonne mancanti. Può essere ripetuto e gestisce anche una 09 applicata solo in parte. Non elimina volumi, non ricrea tabelle presenti e non riscrive richieste, allegati, contratti o disponibilità. Trova anche Docker Desktop installato per il solo utente fuori dal PATH.

**Non eseguire indiscriminatamente tutti gli SQL:** la 09 contiene CREATE non ripetibili; la 03 aggiorna il fabbisogno e la 04 modifica disponibilità/contratti dei dati dimostrativi. Questi ultimi due script vanno valutati separatamente su installazioni molto vecchie. Le nuove modifiche vanno aggiunte in `db/init` e come nuova migrazione numerata, senza riscrivere gli script già condivisi.

Per provare l'aggiornamento in cinque schemi temporanei isolati (Edoardo, Antonio, parziale, vecchio e nuovo), senza intervenire sui dati dell'applicazione:

```powershell
powershell -NoProfile -File db/aggiorna-schema.ps1 -VerificaScenari
```

### Accesso e permessi
All'avvio si fa l'accesso. Ci sono due tipi di utente (`TipoUtente`, da non confondere con il ruolo di lavoro `Ruolo`):

| Tipo | Cosa vede |
|---|---|
| **Titolare** | Dipendenti, Disponibilità dei part-time, Fabbisogno, Turni (generazione e modifica del piano), Ore e retribuzioni (ore lavorate, riepilogo mensile ed esportazione) |
| **Dipendente** | **I miei turni** (sola lettura, solo i suoi) e, se è part-time, **Le mie disponibilità** (solo le sue); da **I miei turni > Scambi di turno** può proporre e accettare scambi. Non vede e non può aprire la sezione dei turni, dei dipendenti o del fabbisogno |

**Account di prova** (solo per lo sviluppo, creati da `db/init/02_seed.sql`):

| Chi | Nome utente | Password |
|---|---|---|
| Titolare | `titolare` | `titolare123` |
| Ognuno dei 18 dipendenti | `nome.cognome` (senza accenti, minuscolo: `mario.rossi`, `nicolo.ferri`) | `dipendente123` |

Esempi: `sara.neri` è part-time (vede anche "Le mie disponibilità"), `anna.gialli` e `paolo.blu` sono a tempo pieno, `nicolo.ferri` è part-time da 24 ore.

Come funziona, in breve:
- Le password **non sono salvate**: nel database c'è solo l'hash (PBKDF2 con sale, `PasswordHasher`). Il messaggio d'errore è lo stesso per "nome inesistente" e "password sbagliata".
- Chi può fare cosa sta in **un solo posto**, la classe `Autorizzazioni`. Il menu nasconde le voci vietate e la finestra principale **ricontrolla** il permesso prima di aprire ogni schermata (nascondere una voce non basterebbe).
- Per aggiungere una schermata riservata: nuova voce in `Funzione`, regola in `Autorizzazioni`, e `richiedi(...)` nel gestore del menu in `MainController`.
- Account in `utente` (uno per dipendente, più il titolare). Il menu **Account > Esci** torna all'accesso.
- Limiti noti: non c'è il cambio password né il blocco dopo troppi tentativi; le credenziali di prova vanno cancellate in un'installazione vera.

## 5. Come lavoriamo
- Prima di iniziare: `Git > Pull`.
- Un ramo per storia (ad esempio `feature/US-01-registrazione`); nessun commit diretto su `main` una volta iniziato lo sviluppo, ma una pull request e la revisione di un altro del gruppo.
- Il messaggio di commit cita l'ID della storia (ad esempio `US-01: form di inserimento`).
- Una storia è finita solo se compila, i suoi criteri di accettazione hanno un test che passa, qualcun altro ha letto il codice e funziona partendo da zero seguendo questo README.
- Dopo un `pull` che cambia il `pom.xml`: *Reload All Maven Projects*.
- Nessuna password reale nel repository.

## 6. Problemi comuni
| Sintomo | Cosa fare |
|---|---|
| `docker compose up` dice "failed to connect to the docker API" o "daemon is not running" | Avviare Docker Desktop e aspettare che sia pronto. |
| Errore "ports are not available" sulla 3306 | Un altro MySQL usa la porta: creare `.env` con `MYSQL_PORT=3307` (vedi sezione Database). |
| L'app scrive "Database non raggiungibile" | Il database è spento (`docker compose up -d --wait`) oppure la porta in `.env` non coincide con quella di Docker. |
| `mvnw test` mostra `Skipped: 30` | I test del database non l'hanno trovato: controllare che sia acceso. |
| `DatabaseTest` fallisce con "Schema vecchio" o "non coincide con l'enum Ruolo" | Confrontare lo schema locale con `db/init` e applicare le migrazioni mancanti, conservando i dati. |
| "JavaFX runtime components are missing" | Si è avviato con il Play standard: usare `javafx:run` dal pannello Maven. |
| `mvnw` dice che non trova `JAVA_HOME` | Impostare la variabile d'ambiente `JAVA_HOME` sulla cartella della JDK 21 e riavviare IntelliJ. |
| Dopo un `pull` mancano classi o dipendenze | Pannello Maven, *Reload All Maven Projects*. |
| Dopo un pull mancano tabelle | Applicare le migrazioni mancanti indicate nella sezione Database, senza eliminare il volume. |
| Ho cambiato lo schema ma il database non cambia | Gli script `db/init` partono solo alla creazione: sul database esistente eseguire la migrazione corrispondente. |
| `mvnw test` fallisce con "MySQL Server locale non trovato" | I test del database cercano un MySQL Server installato sul PC. Se non c'è, escluderli con `.\mvnw test -DexcludedGroups=database`. |
---

By IDisagili.

## US22 / US17: migrazioni e integrazione Sprint 3

Le migrazioni di Antonio sono ora `08_assegnazione_caposala.sql` e
`09_richieste_malattia.sql`: i numeri 06 e 07 sono riservati alle migrazioni
assenze e richieste ferie/permessi di Edoardo su main. La rinomina non richiede
alcuna cancellazione o ricreazione delle tabelle.

| Situazione locale | Operazione |
|---|---|
| Database nuovo | Gli script `db/init` includono caposala, richieste e certificati con stato e nota. Non eseguire di nuovo le CREATE TABLE delle migrazioni. |
| Database precedente a US22/US17 | Applicare 08, poi 09. La nuova 09 comprende gia stato e nota. |
| Gia applicate le vecchie `06_assegnazione_caposala.sql` e `07_richieste_malattia.sql` | Non ripetere 08/09. Applicare soltanto `10_stato_certificato.sql`. |

La 10 aggiunge le colonne mancanti senza cancellare richieste o PDF; i documenti
preesistenti ricevono `INVIATO` e nota nulla. Le colonne gia presenti non sono
riscritte. Prima verificare che esista `certificato_malattia`.
Le migrazioni di Edoardo `06_assenze.sql` e `07_richieste_assenza.sql` sono incluse:
su un database esistente applicarle se mancanti, nell'ordine 06 e 07.

Comando consigliato, uguale per il database di Edoardo e quello di Antonio:

```powershell
powershell -NoProfile -File db/aggiorna-schema.ps1
```

Lo script controlla l'esistenza di ogni tabella prima di eseguire la sua CREATE originale.
Non usare `docker compose down -v` per aggiornare dati da conservare.

### Contratto di integrazione

- `GenerazioneTurniService.Esito.violazioni` contiene soltanto i vincoli dei turni;
  i messaggi US22 sono in `avvisiCaposala`, lista separata e immutabile.
- Dopo l'integrazione con US06A la proposta e la conferma automatica dei caposala avvengono
  **dopo l'intera analisi di copertura**, incluso `piano = analisi.piano()`.
  Applicarle prima perderebbe gli incarichi sul piano ricostruito da Edoardo.
- **Caposala assente (US22, criterio 3):** se la persona incaricata va in ferie, permesso o malattia,
  oppure non è più nel turno, "Modifica piano" mostra l'avviso "manca il caposala" con i camerieri
  full-time di quel turno che possono sostituirla. In "Visualizza caposala" la riga è in rosso e gli
  assenti non si possono scegliere né confermare. L'avviso da solo non blocca il salvataggio.
- Ogni `CertificatoMalattia` conserva il proprio `stato` e `notaCaposala`.
  Gli stati sono tre: `INVIATO`, `VALIDATO`, `RIFIUTATO` (la migrazione 14 ha tolto
  `DA_CORREGGERE` e `DA_VALIDARE`); la nota e facoltativa, massimo 2000 caratteri.
- Invio iniziale e proroga personale creano documenti `INVIATO` senza nota:
  il dipendente non puo attribuirsi una validazione o la nota del caposala.
- Questa modifica prepara dati e persistenza. Il controllo del caposala (US23: autore del controllo
  e nota) resta da integrare; la validazione del titolare e la visualizzazione degli stati
  nella lista sono nella sezione US15 qui sotto.

## US15: validazione dei certificati medici

Menu **Certificati medici** (solo titolare). La migrazione `13_valutazione_certificato.sql` aggiunge
`motivo_rifiuto`, `valutato_il` e `valutato_da`; la `14_stati_certificato_semplificati.sql`
riduce gli stati a tre e riporta a `INVIATO` i certificati che erano `DA_VALIDARE` o `DA_CORREGGERE`
(commenti e note restano). Le applica `db/aggiorna-schema.ps1`.

- Il titolare vede i certificati dal momento dell'invio (`INVIATO`) e puo decidere subito: non aspetta
  il caposala. Il controllo del caposala e una nota in piu, non un passaggio obbligato
  (decisione del gruppo, dicembre).
- Il controllo del caposala (US23) **non cambia lo stato**: aggiunge commenti in `commento_certificato`.
  Il titolare li legge accanto al documento: la colonna "Controllo del caposala" dice chi ha commentato
  e il riquadro "Commenti del caposala" li mostra tutti, uno per riga (giorno, servizio, autore, testo).
  Un certificato con una decisione (`VALIDATO` o `RIFIUTATO`) non si commenta piu. Un documento sbagliato
  lo rifiuta il titolare, con un motivo.
- Validando, il certificato diventa `VALIDATO` e i suoi giorni entrano nella tabella `assenza` (`MALATTIA`).
- Rifiutando serve un motivo, che il dipendente legge nelle sue richieste.
