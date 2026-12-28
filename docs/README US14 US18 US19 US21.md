# US14, US18, US19, US21

Nessuna tabella nuova e nessuna migrazione: bastano gli script già presenti (compresi 16 e 17 di US12/US16).

## US14 - Richiesta di scambio (menu **I miei turni > Scambi di turno**, dipendenti)

1. Si sceglie la settimana, un proprio turno e il turno di un collega con lo stesso ruolo.
2. La richiesta parte solo se mancano almeno 3 ore a entrambi i turni, non ci sono assenze o altri scambi
   sugli stessi turni, lo scambio non aggiunge violazioni US07 e i part-time restano nelle loro fasce.
3. Il collega accetta o rifiuta nella stessa schermata. Se accetta, da qui in poi è US12:

| Scambio tra | Decide |
|---|---|
| dipendente e dipendente | il caposala del servizio di chi ha proposto |
| caposala e dipendente, dipendente e caposala, caposala e caposala | il titolare |

"Caposala" significa incaricato **nel turno che viene scambiato**. Il titolare vede tutti gli scambi in
**Turni > Scambi > Storico** (US16).

È uno **scambio**: ciascuno cede un turno e ne riceve uno. La sostituzione senza contropartita resta
quella del titolare (US13).

## US21, US18, US19 - menu **Ore e retribuzioni** (titolare)

- **Ore lavorate**: periodo a scelta, per dipendente.
- **Riepilogo mensile e consulente**: ore e retribuzioni del mese; *Esporta per il consulente* salva un file
  Excel (`.xlsx`) con un foglio di riepilogo e uno di dettaglio. Il file non richiede librerie aggiuntive.

Regole del calcolo (`ConsuntivoService`):

- conta un turno del piano salvato quando è terminato, tolti i minuti di ferie, permesso o malattia;
- dopo uno scambio o una sostituzione le ore vanno a chi ha il turno nel piano;
- straordinario = ore oltre il contratto nella settimana (lunedì-domenica);
- ogni turno è pagato al costo orario del contratto di quel giorno.

### Maggiorazioni, ferie, permessi e tasse

Riferimento: CCNL Pubblici Esercizi e regole fiscali 2026. Valori presi da guide, non dal testo ufficiale:
vanno confermati con il consulente del lavoro.

| Voce | Regola applicata |
|---|---|
| Straordinario | +30%; +60% per le ore tra le 24 e le 6 |
| Ferie | 26 giorni l'anno su 6 giorni a settimana (173 h 20 a tempo pieno), 1/12 al mese |
| Permessi | 104 ore l'anno a tempo pieno (8 h 40 al mese) |
| Maturazione | mesi con almeno 15 giorni di contratto; part-time in proporzione; nessuna scadenza |
| Pagamento | al costo orario, fino al maturato; l'eccedenza è segnalata e non pagata |
| Trattenute | INPS 9,19%; IRPEF 23/33/43% sul mese x 12; detrazioni e sostegni ai redditi bassi |

Semplificazioni: niente maggiorazioni per notturno e festivo ordinari, malattia non pagata, niente
addizionali locali, carichi di famiglia, TFR, tredicesima e quattordicesima; il contratto prevede un
accesso graduale ai permessi per i neoassunti, qui non applicato.

## Prove

`RichiestaScambioUS14MySqlIT` usa un MySQL temporaneo in Docker e parte solo su richiesta:

```powershell
.\mvnw.cmd test "-Dtest=RichiestaScambioUS14MySqlIT" "-Dus14.docker=true"
```
