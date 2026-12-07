# Generazione piu rapida delle settimane con molti festivi

Branch: `perf/edoardo-us06a-settimane-intensive`.

## Problema osservato

Con sette festivi, la ricerca poteva dedicare minuti a combinazioni di nuovi
assunti che sembravano sufficienti guardando soltanto le ore settimanali.
I logpoint del debugger hanno mostrato che l'organico attuale veniva escluso
rapidamente, mentre l'attesa avveniva durante le prove di assunzione dei camerieri.

## Ottimizzazione

`RicercaCopertura` ora prepara limiti di capacita per ciascun profilo e li riusa:

- Ore e capacita devono essere utilizzabili nei servizi ancora da riempire.
  Non si contano alternative riferite soltanto a servizi gia chiusi.
- Un ulteriore controllo combina numero di servizi, durate e quota part-time.
  Permette di escludere subito alcune combinazioni prima di assegnare le persone.

Le combinazioni scartate sono matematicamente insufficienti. Non vengono introdotti
timeout di ricerca, risultati approssimati o aumenti della memoria dell'app.
Restano la cache con budget di 4 MiB, i vincoli US07 e la ricerca del minimo numero
di assunti, con meno ore contrattuali a parita di persone. I nuovi limiti richiedono
array aggiuntivi, proporzionali ai profili e ai 14 servizi, riutilizzati nella ricerca.

### Perche il controllo e sicuro

Si indica con D la durata del servizio piu lungo. Ogni servizio assegnato a un
full-time riceve peso D; per un part-time il peso e la durata effettiva.
Una copertura completa deve avere peso almeno pari alla somma, per ogni riga,
di `posti * D - quotaPartTime * (D - durata)`.
Per ogni persona si calcola il massimo peso di una combinazione valida. Se la
somma di questi massimi non raggiunge il minimo richiesto, non esiste una copertura.

Esempio dei camerieri con sette festivi: sono richiesti 14 pranzi e 35 cene,
da 4,5 e 6,5 ore. La quota permette al massimo 7 part-time a pranzo. Il peso
minimo necessario e quindi `49 * 6,5 - 7 * 2 = 304,5`.
Con sei full-time e part-time da 20/20/24 ore, la capacita pesata e al massimo
`6 * 6 * 6,5 + 20 + 20 + 24 = 298`: un solo full-time aggiuntivo non basta.
Questo si dimostra senza enumerare tutte le distribuzioni dei turni.

Durante la ricerca si prendono anche i massimi calcolati mantenendo gli assegnati
ed escludendo i servizi chiusi. Il minore dei due resta un limite superiore sicuro.

## Misure e verifiche

Simulazione con dati locali, settimana **23-29 novembre 2026**, tutti i giorni
festivi, senza salvare piani o assunzioni:

- Generazione e analisi: **1,94 secondi** con heap dei test da 128 MB.
- Stesso caso con heap da 64 MB: **2,40 secondi**.
- Consigli: 1 cuoco part-time, 2 camerieri (1 full-time + 1 part-time),
  1 lavapiatti part-time. Le durate contrattuali restano 40/20 ore.

Le misure comprendono le letture del database e dipendono da macchina, dati e
vincoli della settimana. Non costituiscono un limite massimo per ogni possibile
organico. Il precedente tempo di tre minuti e quello segnalato dall'utente;
non e una misura completa ottenuta sullo stesso dataset durante questa verifica.

Il caso dei camerieri e riprodotto anche senza database: il test controlla
il minimo di due assunti e verifica una copertura completa con i contratti consigliati.
Il confronto con l'enumeratore indipendente copre ora anche durate differenti e
quote da zero a tutti i posti, con cache disattivata, minima e normale: 900 confronti.

Per ripetere la misura sulla settimana desiderata:

```powershell
mvn test -Dtest=GenerazioneSetteFestiviDatabaseTest '-Dturnogiusto.settimanaStress=2026-11-23' '-DargLine=-Xmx128m'
```

Il risultato viene scritto in `target/generazione-sette-festivi.txt`.

Verifica completa del 7 dicembre 2026: `mvn clean verify '-DargLine=-Xmx128m'`
completato con **451 test superati**, zero fallimenti, errori o test saltati.
Inclusi i test precedenti, le assenze, MySQL, JavaFX e la creazione del JAR.
