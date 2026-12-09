-- US15: esito del titolare sul certificato (motivo del rifiuto, quando e chi ha deciso).
-- Richiede certificato_malattia esistente. Si puo' rieseguire: se le colonne ci sono gia' non fa nulla.
-- Il controllo del caposala (US23) non sta qui: sono i commenti di commento_certificato (migrazione 12).
SET @colonna_presente = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'certificato_malattia'
      AND column_name = 'motivo_rifiuto'
);
SET @ddl = IF(@colonna_presente = 0,
    'ALTER TABLE certificato_malattia
        ADD COLUMN motivo_rifiuto VARCHAR(2000) NULL,
        ADD COLUMN valutato_il DATETIME(6) NULL,
        ADD COLUMN valutato_da INT UNSIGNED NULL,
        ADD CONSTRAINT fk_certificato_malattia_valutatore FOREIGN KEY (valutato_da) REFERENCES utente(id)',
    'SELECT ''valutazione certificato gia presente'' AS esito');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;

-- Pulizia: una versione provvisoria di questa migrazione aggiungeva controllato_da, ora inutile.
SET @controllato_da_presente = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'certificato_malattia'
      AND column_name = 'controllato_da'
);
SET @ddl = IF(@controllato_da_presente > 0,
    'ALTER TABLE certificato_malattia DROP FOREIGN KEY fk_certificato_malattia_controllore, DROP COLUMN controllato_da',
    'SELECT ''controllato_da gia assente'' AS esito');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;
