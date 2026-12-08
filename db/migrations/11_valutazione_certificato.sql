-- US15 (e US23): chi ha controllato il certificato ed esito del titolare.
-- Richiede certificato_malattia esistente. Si puo' rieseguire: se le colonne ci sono gia' non fa nulla.
-- controllato_da = caposala che ha controllato (US23); NULL = arrivato al titolare senza controllo.
SET @colonna_presente = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'certificato_malattia'
      AND column_name = 'motivo_rifiuto'
);
SET @ddl = IF(@colonna_presente = 0,
    'ALTER TABLE certificato_malattia
        ADD COLUMN controllato_da INT UNSIGNED NULL,
        ADD COLUMN motivo_rifiuto VARCHAR(2000) NULL,
        ADD COLUMN valutato_il DATETIME(6) NULL,
        ADD COLUMN valutato_da INT UNSIGNED NULL,
        ADD CONSTRAINT fk_certificato_malattia_controllore FOREIGN KEY (controllato_da) REFERENCES dipendente(id),
        ADD CONSTRAINT fk_certificato_malattia_valutatore FOREIGN KEY (valutato_da) REFERENCES utente(id)',
    'SELECT ''valutazione certificato gia presente'' AS esito');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;
