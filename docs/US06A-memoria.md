# Correzione del consumo di memoria di US06A

Branch: `fix/edoardo-us06a-memoria-ricerca`.

## Causa verificata

La ricerca conservava tutti gli stati esclusi in un `HashSet<String>` senza limite.
Ogni nuovo tentativo creava anche array, stringhe e insiemi temporanei. Nelle
settimane difficili la memoria poteva esaurirsi; JavaFX poteva essere il primo
componente a mostrare l'errore, condividendo l'heap con la generazione.

Prima della correzione, `NataleSimulazioneDatabaseTest` con `-Xmx128m` ha riprodotto
`OutOfMemoryError: Java heap space: failed reallocation of scalar replaced objects`.
Lo stack registrato da Maven arrivava a `RicercaCopertura.stato`, durante
`Arrays.toString`, passando da `completa` e `riempi`.

Un logpoint non sospensivo in IntelliJ ha osservato 10.000 stati conservati,
8 persone, 14 servizi e 123.922.464 byte di heap occupato complessivamente.
Questo valore include l'intero processo di test: non e una misura della sola cache.

Il caso segnalato dall'utente, settimana 17-23 novembre 2025 con festivi dal martedi
al venerdi, e coperto da `GenerazioneMemoriaDatabaseTest`. Con i dati locali attuali
non falliva neppure prima della correzione; il difetto di memoria e stato riprodotto
nelle simulazioni natalizie dello stesso generatore. Entrambi i casi sono stati
verificati dopo la correzione. Le simulazioni non salvano piani o nuove assunzioni.

## Correzione

- `CacheStatiImpossibili` usa array numerici con un budget fisso di 4 MiB per ricerca.
  Nel caso osservato dal debugger, gli array occupano 2.392.064 byte e contengono
  32.768 posizioni, con chiavi di 9 numeri ciascuna.
- Le collisioni confrontano la chiave completa. Sostituire una voce puo richiedere
  un ricalcolo, ma non puo far scartare una soluzione diversa.
- `RicercaCopertura` riutilizza una chiave per livello della ricerca e confronta
  direttamente i colleghi equivalenti: evita stringhe e insiemi temporanei a ogni passo.

Non ci sono limiti al numero di tentativi, timeout usati come prova di impossibilita
o aumenti della memoria assegnata all'applicazione. Restano invariati ordine delle
prove di assunzione, contratti 20/40 ore, vincoli e obiettivo di minimo personale.
Il limite di 4 MiB riguarda la cache; il resto dei dati della ricerca dipende
dalle dimensioni dell'organico e dai servizi.

## Verifiche

I 300 casi del confronto con l'enumeratore indipendente vengono ora eseguiti
senza cache, con cache da 128 byte e con il budget normale: 900 confronti.
Prove dedicate controllano collisioni con hash identico, riutilizzo delle chiavi,
saturazione con 100.000 inserimenti e cache disattivata.

I test sulle assunzioni minime, le simulazioni natalizie e il caso del 17 novembre
sono passati con heap da 128 MB e poi da 64 MB. Il test eseguito dall'IDE durante
la diagnosi aveva inoltre segnalato una classe compilata non trovata; rieseguito
senza compilazioni sovrapposte, e terminato correttamente con codice 0.

Comando per ripetere le prove mirate a memoria ridotta:

```powershell
mvn test '-Dtest=CacheStatiImpossibiliTest,RicercaCoperturaTest,AnalisiCoperturaServiceTest,NataleSimulazioneDatabaseTest,GenerazioneMemoriaDatabaseTest' '-DargLine=-Xmx64m'
```

Verifica finale del 6 dicembre 2026, eseguita dopo il termine della sessione IDE:

```powershell
mvn clean verify '-DargLine=-Xmx128m'
```

Risultato: **449 test superati**, zero fallimenti, errori o test saltati, compresi
tutti i test precedenti, MySQL e JavaFX. Compilazione da zero e creazione del JAR
completate. I parametri di heap riguardano queste prove, non la configurazione dell'app.
