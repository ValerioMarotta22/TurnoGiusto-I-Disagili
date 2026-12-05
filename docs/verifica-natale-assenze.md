# Verifica natalizia e assenze nella modifica manuale

Branch: `feature/edoardo-natale-assenze-modifica-piano`, basato su `feature/edoardo-us11-valutazione`.
Estensione richiesta da Edoardo dopo US10/US11; non comprende certificati, validazione medica o assegnazione del caposala.

## Settimana simulata

21-27 dicembre 2026: lunedi, martedi e mercoledi FERIALE; giovedi 24 e venerdi 25 FESTIVO;
sabato e domenica WEEKEND, secondo la distribuzione richiesta. I due festivi sono selezioni esplicite del piano.

La simulazione legge anagrafiche, contratti, disponibilita, fabbisogni, assenze esistenti e turni confinanti
dal database locale. Le ferie e i permessi aggiuntivi sono simulati in memoria: non vengono salvati
ne richieste, ne assenze, ne piani. Per ogni ruolo si usa come esempio il full-time con ID minore.

Risultati sui dati locali del 1 dicembre 2026; i valori sono posti/servizi rimasti scoperti:

| Scenario | Cuochi | Aiuto cuochi | Camerieri | Lavapiatti |
|---|---:|---:|---:|---:|
| Situazione iniziale | 0 | 0 | 0 | 0 |
| Un cuoco in ferie giovedi/venerdi | 0 | 0 | 0 | 0 |
| Un aiuto cuoco in ferie giovedi/venerdi | 0 | 0 | 0 | 0 |
| Un cameriere in ferie giovedi/venerdi | 0 | 0 | 1 | 0 |
| Un lavapiatti in ferie giovedi/venerdi | 0 | 0 | 0 | 2 |
| Un permesso 23:45-00:15 per una persona di ogni ruolo | 0 | 0 | 0 | 1 |
| Una persona di ogni ruolo in ferie tutta la settimana | 3 | 0 | 6 | 5 |

In tutti gli scenari: nessun dipendente assegnato a un ruolo diverso dal proprio, nessuna assegnazione
sovrapposta alle assenze, invariati orari e fabbisogni delle righe, nessuna violazione US07 nei piani generati.
Le sostituzioni manuali cambiano solo il posto selezionato: le altre righe restano identiche.
Quando non esiste un sostituto idoneo, la scopertura resta visibile; non viene coperta con un ruolo sbagliato.
Questi risultati descrivono il generatore sui dati locali, non dimostrano l'ottimalita globale della copertura.
Come prima, le sostituzioni manuali possono produrre avvisi US07: il titolare li vede e decide; le assenze sono invece bloccanti.

## Uso della schermata

1. In **Turni > Modifica piano**, caricare la settimana.
2. **Ferie e permessi (N)** apre lo sportello con nome, tipo e periodo di ogni assenza effettiva.
3. **Aggiorna assenze** rilegge periodi, candidati e avvisi senza scartare le modifiche in corso.
4. Il menu **con** esclude chi e assente nell'orario specifico del turno. Un permesso a pranzo non esclude
   automaticamente la cena; ferie per l'intera settimana escludono tutti i turni sovrapposti.
5. Chi e gia assegnato e diventa assente resta visibile in **Sostituisci**, cosi e possibile correggere il piano.
   L'elenco degli avvisi identifica i conflitti. Il salvataggio manuale li ricontrolla e li blocca.

Sono considerate anche le code notturne dopo domenica. Gli intervalli hanno inizio incluso e fine esclusa.
Un errore di lettura non viene mostrato come assenza di ferie: compare un messaggio di errore.
Non sono necessarie nuove migrazioni oltre alle 06/07 di US10 e US11.

## Ripetere le verifiche

```powershell
mvn test '-Dtest=ModificaPianoAssenzeTest,ModificaPianoControllerTest,NataleSimulazioneDatabaseTest'
```

L'ultimo test richiede MySQL configurato e produce `target/simulazione-natale.txt` con i risultati aggiornati.
Le altre prove verificano filtro per tutti i ruoli, permessi orari, mezzanotte, approvazioni successive alla scelta,
blocco del salvataggio, conservazione dei festivi, cambio settimana, errori di lettura e sportello JavaFX.
La verifica grafica usa anche le dimensioni normali dell'app (1000x700), controllando che **Salva piano** resti visibile.

Verifica completa eseguita con `mvn test` il 1 dicembre 2026: 407 test, zero fallimenti,
zero errori e zero test saltati, inclusi MySQL e JavaFX.
