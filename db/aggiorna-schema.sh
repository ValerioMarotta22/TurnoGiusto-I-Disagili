#!/bin/sh
# Eseguito dentro il container MySQL. Usa le migrazioni originali, senza riscriverle.
set -eu
cd "$(dirname "$0")"
export MYSQL_PWD="${MYSQL_PASSWORD:?Password del container non configurata}"
: "${MYSQL_USER:?Utente del container non configurato}"
: "${MYSQL_DATABASE:?Database del container non configurato}"

sql() { mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE" --batch --skip-column-names "$@"; }
presente() {
    sql -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='$1'"
}

# Non inizializzare alla cieca un database che non appartiene al progetto.
for tabella in dipendente contratto disponibilita fabbisogno piano turno assegnazione_turno utente; do
    if [ "$(presente "$tabella")" != 1 ]; then
        echo "Manca la tabella di base $tabella. Verificare db/init e il database selezionato." >&2
        exit 1
    fi
done

# Backup prima di qualunque DDL, inclusi i PDF (mai stampati sul terminale).
umask 077
mysqldump --single-transaction --skip-lock-tables --no-tablespaces --hex-blob \
    --set-gtid-purged=OFF -u"$MYSQL_USER" "$MYSQL_DATABASE" > backup-prima.sql

crea_se_manca() {
    tabella="$1"
    file="$2"
    if [ "$(presente "$tabella")" = 1 ]; then
        echo "Presente: $tabella (conservata)"
        return
    fi
    # La 09 contiene due CREATE non rieseguibili: estraiamo solo la tabella mancante.
    # Nessuna modifica alle colonne, ai vincoli o agli script di Antonio/Edoardo.
    awk -v tabella="$tabella" '
        $0 ~ "^CREATE TABLE( IF NOT EXISTS)? " tabella "[ (]" { stampa=1 }
        stampa { print }
        stampa && /ENGINE=InnoDB;/ { trovato=1; exit }
        END { if (!trovato) exit 1 }
    ' "$file" > tabella-mancante.sql
    sql < tabella-mancante.sql
    echo "Creata: $tabella da $file"
}

crea_se_manca piano_festivo migrations/05_piano_festivo.sql
crea_se_manca assenza migrations/06_assenze.sql
crea_se_manca richiesta_assenza migrations/07_richieste_assenza.sql
crea_se_manca assegnazione_caposala migrations/08_assegnazione_caposala.sql
crea_se_manca richiesta_malattia migrations/09_richieste_malattia.sql
crea_se_manca certificato_malattia migrations/09_richieste_malattia.sql

# Aggiornamento gia previsto da Antonio per le installazioni US17 precedenti.
# Lo script 10 aggiunge solo stato/nota mancanti, conservando quelli esistenti.
sql < migrations/10_stato_certificato.sql
# US23: conserva i codici esistenti; crea la tabella solo se manca.
crea_se_manca codice_servizio_caposala migrations/11_gestione_caposala.sql
# US23: tabelle additive e recupero dei legami dai piani attuali, senza alterare documenti.
sql < migrations/12_commenti_certificati.sql
# US15: esito del titolare sul certificato. Si puo rieseguire.
sql < migrations/13_valutazione_certificato.sql
# US15: stati del certificato ridotti a INVIATO, VALIDATO, RIFIUTATO. Si puo rieseguire.
sql < migrations/14_stati_certificato_semplificati.sql
# La migrazione 15 delle sostituzioni viene applicata separatamente (US13).
crea_se_manca richiesta_scambio migrations/16_richieste_scambio.sql
sql < migrations/17_incarichi_scambio.sql
echo 'Schema aggiornato. Documenti e commenti conservati; collegamenti ai servizi aggiornati.'
sql -e 'SHOW TABLES'
