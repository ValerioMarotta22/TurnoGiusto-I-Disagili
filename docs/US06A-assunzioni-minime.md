# Copertura e assunzioni suggerite in US06A

Branch `feature/edoardo-us06a-assunzioni-minime`, successivo a
`test/edoardo-reinvio-assenze-pianificazione`. Nessuna migrazione e nessuna nuova
dipendenza. I due branch mantengono le modifiche precedenti di Edoardo.

## Comportamento

La generazione continua a mostrare una bozza anche quando il personale non basta.
Un riquadro rosso, separato dal messaggio di salvataggio, spiega che la copertura
completa e impossibile con l'organico disponibile e propone le assunzioni minime
per ciascun ruolo interessato. Il riquadro resta visibile dopo **Salva bozza** e
si aggiorna alla generazione successiva. Piu ruoli sono leggibili scorrendo il riquadro,
senza nascondere la tabella. Non vengono creati dipendenti o contratti nel database.

I nuovi contratti simulati sono **part-time da 20 ore** e **full-time da 40 ore**,
come nell'esempio richiesto. Sono ipotizzati disponibili nei servizi necessari,
senza assenze o turni confinanti. I contratti esistenti conservano le proprie ore
effettive, date di validita e disponibilita. Il consiglio vale per la settimana
selezionata e puo richiedere di redistribuire i turni dei dipendenti esistenti.

La ricerca minimizza prima il numero di persone; a parita di persone minimizza
le ore contrattuali aggiunte. Per esempio, 60 ore aggiuntive possono richiedere
1 full-time + 1 part-time, ma se sono concentrate in servizi contemporanei o
la quota dei camerieri non lo permette, possono servire contratti diversi.

## Struttura a livelli

- `SuggerimentoAssunzione`: risultato di dominio, ruolo e numero dei due contratti.
- `AnalisiCoperturaService`: costruisce le combinazioni valide per ogni persona
  usando il verificatore US07 esistente; analizza ogni ruolo scoperto separatamente.
- `RicercaCopertura`: cerca una copertura completa per quel ruolo, senza database
  o JavaFX. Usa combinazioni rappresentate da bit, una riga per ciascun servizio.
- `GenerazioneTurniService`: passa all'analisi i candidati gia filtrati per ruolo,
  contratto, disponibilita, assenze e sovrapposizioni con lo storico.
- `GenerazioneTurniController`: mostra il risultato e legge anche i turni confinanti
  salvati attraverso `PianoRepository`, ora disponibili da US06B.

Non sono state cambiate le regole di Antonio in US07 o le funzioni mediche di Valerio.
L'estensione del risultato di generazione mantiene il vecchio costruttore a quattro
argomenti per gli altri chiamanti. I verificatori personalizzati o assenti continuano
a funzionare, ma non producono consigli presentati come assunzioni minime.

## Cosa viene verificato

Prima delle assunzioni si cerca una soluzione con tutte le persone gia disponibili:
un buco lasciato dall'ottimizzazione locale non dimostra che serva assumere.
Se si trova una soluzione completa, la bozza la utilizza e il riquadro non compare.
Se non esiste, si provano 1, 2, 3... nuove persone e, per ogni numero, tutte le
combinazioni di full-time e part-time partendo da quella con meno ore.

Sono rispettati monte ore individuale, riposo di 11 ore, giorno libero settimanale,
divieto di pranzo e cena nello stesso giorno, contratti validi, disponibilita,
assenze anche oltre mezzanotte, turni confinanti e quota part-time dei camerieri.
I ruoli sono indipendenti per le regole attuali; il minimo totale e la somma dei
minimi per ruolo. La ricerca scarta simmetrie e stati impossibili gia visitati,
ma non interrompe le prove per un numero arbitrario di tentativi.

Dal 6 dicembre 2026 la memoria degli stati gia visitati usa una cache compatta
con budget massimo di 4 MiB per ricerca. Le chiavi sono numeriche e riutilizzate;
la cache confronta sempre lo stato completo, anche in caso di collisione.
Quando sostituisce un elemento, un eventuale stato dimenticato viene ricalcolato:
il minimo delle assunzioni resta esatto. Non e stata aumentata la memoria dell'app.
Diagnosi e verifiche sono descritte in [US06A-memoria.md](US06A-memoria.md).

Dal 7 dicembre 2026 la ricerca usa anche limiti di capacita che combinano numero
di servizi, durata e quota part-time, ed escludono le ore spendibili soltanto in
servizi gia riempiti. Questi controlli scartano solo combinazioni dimostrate
impossibili; l'obiettivo di assunzioni minime resta invariato. Misure e prova
con sette festivi: [US06A-prestazioni.md](US06A-prestazioni.md).

Il modello supportato ha al massimo 14 righe per ruolo: due servizi per giorno.
Orari impossibili anche per un nuovo full-time o dati oltre questo modello producono
un messaggio esplicito, lasciando la bozza visibile, senza inventare assunzioni risolutive.
La ricerca completa puo impiegare piu tempo con molti dipendenti diversi: rimane
nel task in background. La bozza parziale conservata quando l'organico non basta
non viene presentata come il massimo matematico dei posti copribili.

## Prove

`AnalisiCoperturaServiceTest` verifica il caso 60 = 40 + 20 con una copertura valida,
il caso in cui 60 ore richiedono invece due full-time, quota dei camerieri, riposi,
servizi simultanei, contratti di piu persone, redistribuzione senza assunzioni,
distinzione dei ruoli e assenza di persone ipotetiche nella bozza.

`RicercaCoperturaTest` confronta 300 problemi riproducibili con un enumeratore
indipendente di tutte le combinazioni, per verificare che le potature non perdano soluzioni.
`NataleSimulazioneDatabaseTest` legge i dati locali e simula sette scenari senza
salvarli: `target/simulazione-natale.txt` include ora i consigli per ciascun ruolo.
La prova JavaFX verifica comparsa, permanenza dopo il salvataggio e scomparsa
alla successiva generazione completa, e produce `target/generazione-assunzioni.png`.

Il reinvio delle ferie e dei permessi e verificato separatamente da
`GestioneRichiesteDatabaseTest`: le nuove date ricompaiono al titolare in attesa;
dopo l'approvazione sono applicate da generatore, candidati e salvataggio manuale.
Le prove JDBC creano dati propri e li eliminano per ID.

Verifica finale del 5 dicembre 2026: `mvn clean verify` completato con successo,
444 test eseguiti, zero fallimenti, zero errori e zero test saltati. La compilazione
da zero comprende tutte le prove precedenti e nuove, MySQL, JavaFX e creazione del JAR.
Controllata anche l'immagine della schermata a 1000x700: orari completi, avviso
scorrevole, tabella e pulsante di salvataggio rimangono utilizzabili.
