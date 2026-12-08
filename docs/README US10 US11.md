# US10 e US11 — Ferie, permessi e aggiornamenti ai turni

Riepilogo delle funzionalità realizzate da Edoardo e dei collegamenti con la pianificazione.

## US10 — Richiesta di ferie e permessi

Il dipendente può:

- Richiedere ferie indicando i giorni, oppure permessi indicando anche gli orari. Per le nuove ferie, **Dal** propone oggi e **Al** il giorno successivo; cambiando **Dal**, la proposta di **Al** segue la nuova data. La fine resta modificabile liberamente.
- Scrivere un motivo o scegliere uno dei suggerimenti predefiniti, che riempiono il campo e restano modificabili.
- Consultare le proprie richieste e la risposta del titolare: **giallo** per quelle in attesa, **rosso** per le rifiutate e **verde** per le approvate.
- Modificare periodo e descrizione oppure eliminare una richiesta in attesa o rifiutata. Una richiesta rifiutata e reinviata torna **in attesa** al titolare.

Le richieste già approvate sono bloccate. Non è possibile inviare o modificare una richiesta facendo iniziare il periodo in una data passata.

## US11 — Valutazione del titolare

Il titolare consulta le richieste in attesa e può **approvarle o rifiutarle**, aggiungendo una nota facoltativa. Il dipendente vede l'esito aggiornando la propria schermata.

Selezionando una richiesta, vede anche **se il fabbisogno minimo resta copribile**: la simulazione esclude il dipendente nelle date richieste e cerca sostituzioni rispettando assenze, disponibilità e vincoli. Il riquadro è verde se la copertura è possibile, rosso se manca personale e giallo se servono verifiche. Mostra anche quali turni del piano salvato vanno riassegnati. Il titolare mantiene la decisione finale.

Il controllo usa orari e fabbisogni del piano salvato, compresi quelli dei festivi. Senza piano propone una simulazione provvisoria sul calendario ordinario; per richieste su più settimane mostra il risultato di ciascuna e richiede di verificare anche la pianificazione complessiva. **Verifica copertura** ripete il controllo con i dati aggiornati. Il calcolo e le letture della schermata avvengono in background: la finestra resta reattiva e le operazioni duplicate sono disabilitate durante l'attesa.

L'anteprima non salva assenze né modifica piani. Se il dipendente cambia la richiesta mentre il titolare la valuta, occorre aggiornare l'elenco prima di approvarla.

Solo l'approvazione registra l'assenza e la rende disponibile alla pianificazione. Se una richiesta rifiutata viene modificata e reinviata, l'approvazione riguarda il **nuovo periodo**.

## Aggiornamenti alle US precedenti

**US06A — Generazione del piano**

- Ferie e permessi approvati escludono il dipendente dai turni interessati, anche quando il servizio termina dopo mezzanotte.
- Prima di segnalare una carenza, il generatore cerca una copertura completa redistribuendo il personale disponibile.
- Se l'organico non basta, la bozza resta visibile e compare un riquadro rosso con le **assunzioni minime per ruolo**, distinguendo part-time da **20 ore** e full-time da **40 ore**. Il consiglio considera anche riposi e distribuzione dei turni, ipotizzando nuovi assunti disponibili nei servizi necessari.
- **Memoria:** il programma conserva solo una quantità limitata di tentativi già controllati, invece di accumularli senza fine. Questo corregge l'esaurimento della memoria individuato nella ricerca, senza aumentare la memoria assegnata all'app.
- **Velocità:** prima di provare tutti gli abbinamenti, scarta quelli sicuramente insufficienti considerando insieme ore, servizi e quota part-time. Nei test locali, una settimana con **sette festivi** viene generata in circa **2–3 secondi**. Il minimo delle assunzioni e i vincoli restano esatti; il tempo dipende dall'organico e dalla settimana.

**US06B — Modifica manuale del piano**

- Chi è assente nell'orario del turno non compare tra i candidati alla sostituzione.
- Uno sportello mostra dipendenti, tipo e periodo delle assenze nella settimana selezionata.
- Le assegnazioni già presenti che entrano in conflitto con un'assenza vengono segnalate e devono essere corrette prima del salvataggio.
- Le sostituzioni mantengono il ruolo richiesto e modificano soltanto il posto scelto.

**Disponibilità e vincoli già esistenti**

Restano validi disponibilità, limiti di ore, riposi e quota dei part-time. Il generatore considera anche i turni delle settimane vicine. Le regole di US07 non sono state cambiate; nella modifica manuale continuano a produrre avvisi, mentre le assenze impediscono l'assegnazione.

I piani già salvati non si aggiornano automaticamente dopo un'approvazione: vanno rigenerati oppure corretti manualmente.

## Verifiche svolte

Verificati reinvio e approvazione delle richieste, sostituzioni, settimana natalizia e sette festivi. Le prove includono anche la generazione con memoria ridotta.
