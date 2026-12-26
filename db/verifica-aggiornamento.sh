#!/bin/sh
# Regressione MySQL: solo schemi temporanei distinti dal database dell'applicazione.
# Eseguire nel container dopo avervi copiato l'intera cartella db.
set -eu
cd "$(dirname "$0")"
export MYSQL_USER=root
export MYSQL_PASSWORD="${MYSQL_ROOT_PASSWORD:?Serve la password root del container di sviluppo}"
export MYSQL_PWD="$MYSQL_PASSWORD"
creati=''
root_sql() { mysql -uroot --batch --skip-column-names "$@"; }
sql() { root_sql "$MYSQL_DATABASE" "$@"; }
cleanup() {
    for nome in $creati; do
        case "$nome" in
            turnogiusto_schema_test_*) root_sql -e "DROP DATABASE $nome" ;;
            *) echo 'Nome inatteso: pulizia interrotta' >&2; return 1 ;;
        esac
    done
}
trap cleanup EXIT

for caso in edoardo antonio parziale vecchio nuovo; do
    export MYSQL_DATABASE="turnogiusto_schema_test_$$_$caso"
    # Se CREATE fallisce, lo schema non entra nella lista da rimuovere.
    root_sql -e "CREATE DATABASE $MYSQL_DATABASE CHARACTER SET utf8mb4"
    creati="$creati $MYSQL_DATABASE"
    for file in init/*.sql; do sql < "$file"; done
    # Simula installazioni antecedenti a US23; l'aggiornamento ricreera queste tabelle.
    if [ "$caso" != nuovo ]; then
        sql -e 'DROP TABLE richiesta_scambio; DROP TABLE commento_certificato; DROP TABLE certificato_servizio;'
    fi
    # Una richiesta precedente alla 17 non deve diventare uno scambio ordinario per default.
    if [ "$caso" = vecchio ]; then
        sql < migrations/16_richieste_scambio.sql
        sql -e "INSERT INTO richiesta_scambio (richiedente_id, destinatario_id,
            servizio_richiedente, ruolo_richiedente, inizio_richiedente, fine_richiedente,
            servizio_destinatario, ruolo_destinatario, inizio_destinatario, fine_destinatario)
            VALUES (1,2,'PRANZO','CAMERIERE','2027-01-11 11:30','2027-01-11 16:00',
                    'CENA','CAMERIERE','2027-01-12 18:00','2027-01-13 00:30');"
    fi
    sql -e "CREATE TABLE futura_us (id INT PRIMARY KEY, nota VARCHAR(100)); INSERT INTO futura_us VALUES (1, 'da conservare');"
    case "$caso" in
        edoardo) sql -e 'DROP TABLE certificato_malattia; DROP TABLE richiesta_malattia; DROP TABLE assegnazione_caposala;' ;;
        antonio) sql -e 'DROP TABLE richiesta_assenza; DROP TABLE assenza;' ;;
        parziale) sql -e 'DROP TABLE certificato_malattia;' ;;
        vecchio) sql -e 'ALTER TABLE certificato_malattia DROP COLUMN stato, DROP COLUMN nota_caposala;' ;;
    esac
    # US23: sui database vecchi manca la tabella; su quello nuovo conserviamo
    # un codice esistente, anche senza un incarico attivo (che non autorizza accessi).
    if [ "$caso" = nuovo ]; then
        sql -e "INSERT INTO codice_servizio_caposala (codice,dipendente_id,giorno,servizio)
            VALUES ('0123456789ABCDEF0123456789ABCDEF',1,'2026-12-01','CENA');"
    else
        sql -e 'DROP TABLE codice_servizio_caposala;'
    fi
    if [ "$caso" = antonio ] || [ "$caso" = vecchio ] || [ "$caso" = nuovo ]; then
        sql -e "INSERT INTO richiesta_malattia VALUES (1, 1, 'Storico', '2026-12-01 10:00:00');
            INSERT INTO certificato_malattia (richiesta_id,data_inizio,data_fine,nome_file,contenuto_pdf,data_invio)
            VALUES (1,'2026-12-01','2026-12-02','storico.pdf',0x255044462D312E34,'2026-12-01 10:00:00');"
    fi
    if [ "$caso" = edoardo ] || [ "$caso" = nuovo ]; then
        sql -e "INSERT INTO richiesta_assenza (dipendente_id,tipo,inizio,fine,motivo)
            VALUES (1,'FERIE','2027-01-11','2027-01-12','Da conservare');"
    fi
    if [ "$caso" = nuovo ]; then
        sql -e "INSERT INTO certificato_servizio VALUES (1,'2026-12-01','CENA');
            INSERT INTO commento_certificato (certificato_id,autore_id,giorno,servizio,testo,data_invio)
            VALUES (1,1,'2026-12-01','CENA','Nota da conservare','2026-12-01 12:00:00');"
    fi
    sh aggiorna-schema.sh > "$caso-primo.log"
    # Il conteggio comprende entrambe le tabelle dello sprint e futura_us del test.
    [ "$(sql -e 'SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()')" = 20 ]
    sql -e 'SELECT stato, responsabile_id, avvisi_confermati, richiedente_caposala, destinatario_caposala FROM richiesta_scambio LIMIT 0'
    if [ "$caso" = vecchio ]; then
        [ "$(sql -e 'SELECT COUNT(*) FROM richiesta_scambio WHERE richiedente_caposala IS NULL AND destinatario_caposala IS NULL')" = 1 ]
    fi
    # La tabella US13 fa parte di init e resta indipendente da aggiorna-schema.sh.
    [ "$(sql -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='sostituzione_turno'")" = 1 ]
    [ "$(sql -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='codice_servizio_caposala'")" = 1 ]
    if [ "$caso" = nuovo ]; then
        [ "$(sql -e 'SELECT codice FROM codice_servizio_caposala WHERE dipendente_id=1')" = 0123456789ABCDEF0123456789ABCDEF ]
        [ "$(sql -e 'SELECT testo FROM commento_certificato WHERE certificato_id=1')" = 'Nota da conservare' ]
    else
        [ "$(sql -e 'SELECT COUNT(*) FROM codice_servizio_caposala')" = 0 ]
    fi
    [ "$(sql -e 'SELECT nota FROM futura_us WHERE id=1')" = 'da conservare' ]
    if [ "$caso" = antonio ] || [ "$caso" = vecchio ] || [ "$caso" = nuovo ]; then
        [ "$(sql -e 'SELECT HEX(contenuto_pdf) FROM certificato_malattia WHERE id=1')" = 255044462D312E34 ]
        [ "$(sql -e 'SELECT stato FROM certificato_malattia WHERE id=1')" = INVIATO ]
    fi
    if [ "$caso" = edoardo ] || [ "$caso" = nuovo ]; then
        [ "$(sql -e 'SELECT motivo FROM richiesta_assenza WHERE id=1')" = 'Da conservare' ]
    fi
    # Una seconda esecuzione deve lasciare identici schema e dati, anche delle US future.
    mysqldump -uroot --single-transaction --skip-comments --no-tablespaces --hex-blob \
        --set-gtid-purged=OFF "$MYSQL_DATABASE" > "$caso-prima.sql"
    sh aggiorna-schema.sh > "$caso-secondo.log"
    mysqldump -uroot --single-transaction --skip-comments --no-tablespaces --hex-blob \
        --set-gtid-purged=OFF "$MYSQL_DATABASE" > "$caso-dopo.sql"
    # L'immagine MySQL minimale non include cmp; i dump di queste fixture sono piccoli.
    if [ "$(cat "$caso-prima.sql")" != "$(cat "$caso-dopo.sql")" ]; then
        echo "La seconda esecuzione ha modificato schema o dati: $caso" >&2
        exit 1
    fi
    echo "OK: $caso; dati conservati e seconda esecuzione invariata"
done
