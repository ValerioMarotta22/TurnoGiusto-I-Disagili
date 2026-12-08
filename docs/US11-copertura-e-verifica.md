# US11: copertura prima della valutazione

La tabella del titolare mostra la copertura minima oltre a dipendente e periodo.
Selezionando una richiesta in attesa parte una simulazione in background; il pulsante
**Verifica copertura** permette di ripeterla. Verde significa copribile, rosso non
coperto, giallo da verificare. L'avviso informa la decisione, non impone un rifiuto.

`CoperturaRichiestaService` aggiunge l'assenza soltanto in memoria e richiama
il generatore con vincoli US07. Si considerano ruoli, contratti, disponibilità,
assenze approvate, riposi e turni confinanti. La ricerca delle assunzioni minime,
le ottimizzazioni e il limite di memoria della ricerca non sono cambiati.

Con un piano salvato si usano i suoi fabbisogni e orari, compresi quelli dei festivi.
La simulazione può redistribuire l'intera settimana: i turni del dipendente ancora
presenti nel piano salvato sono segnalati come da riassegnare. Nessun piano viene
salvato dall'anteprima. Una carenza può essere già presente prima della richiesta.

Senza piano, il risultato è provvisorio: si usano i fabbisogni configurati per il
calendario ordinario e si chiede di salvare il piano con gli eventuali festivi.
Per periodi su più settimane vengono mostrate tutte le verifiche settimanali,
inclusa la cena della domenica precedente se prosegue nel periodo richiesto.
Ogni verifica mantiene fissi i piani confinanti salvati: non è una ricerca congiunta
su più settimane, perciò l'esito complessivo resta giallo e richiede una verifica
della pianificazione complessiva. La fine del periodo è esclusa.

Lettura, simulazione e valutazione della schermata US11 avvengono fuori dal thread
JavaFX. Durante l'operazione i comandi che produrrebbero operazioni concorrenti
sono disabilitati. Un errore di calcolo non diventa un esito positivo e consente
di riprovare. L'approvazione confronta nella transazione il periodo visualizzato
con quello corrente: se il dipendente l'ha modificato, chiede di aggiornare.
L'anteprima fotografa i dati al momento del controllo, non prenota personale.

## Verifica dell'8 dicembre 2026

`mvn -q clean verify -DargLine=-Xmx128m`: **465 test, zero fallimenti, errori o saltati**.
La suite comprende JDBC, menu e permessi, pulsanti JavaFX, reinvio delle richieste,
approvazione e assenze nella pianificazione, Natale, sette festivi e memoria US06A.
Le nuove prove includono sostituto disponibile/assente, riposo confinante, permesso
adiacente, domenica notturna, periodo su più settimane, errore DB, richiesta cambiata
dopo l'anteprima e un calcolo sospeso mentre il thread grafico continua a rispondere.
Il test grafico salva `target/us11-copertura.png`, controllato anche visivamente.

Questo verifica i percorsi coperti dalla suite, non certifica ogni combinazione
possibile. Le schermate precedenti conservano alcune letture JDBC sincrone:
la nuova prova con ritardo simulato riguarda US11, non tutte le schermate storiche.

## Branch e pull request

La base remota verificata è `origin/main` a `defb4ff`: contiene già tutti i branch
locali precedenti di Edoardo, integrati tramite PR #32 (`feature/edoardo-sprint3`).
Per questa correzione usare **`fix/edoardo-us11-copertura` → `main`**.
Non occorre riaprire PR dei precedenti branch di Edoardo.

Il controllo di integrazione del codice già su main con gli altri branch remoti
ha rilevato:

- `feature/US20-confronto-equita`: nessun conflitto testuale; il suo comportamento
  integrato richiede comunque i test dopo il merge.
- `feature/US22-US17`: conflitti in `Autorizzazioni`, `Funzione`,
  `GenerazioneTurniService`, `GenerazioneTurniController`, `DatabaseTest` e
  `AutorizzazioniTest`. Va aggiornato e verificato separatamente prima del merge.

Le simulazioni Git non hanno modificato i branch degli altri sviluppatori.
Non sono stati eseguiti push, aperture di PR o merge remoti.
