-- Stati del certificato ridotti a INVIATO, VALIDATO, RIFIUTATO (decisione del gruppo, dicembre):
-- il titolare decide subito, senza aspettare il caposala; il controllo del caposala non e' piu' uno stato
-- ma si riconosce da controllato_da e nota_caposala. DA_VALIDARE e DA_CORREGGERE non servono piu.
-- Richiede la migrazione 10 (colonna stato). Si puo' rieseguire: se l'ENUM e' gia' ridotto non fa nulla.
-- I certificati che erano in uno dei due stati tolti tornano INVIATO: nota e controllo restano dove sono.
SET @vecchi_stati = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'certificato_malattia'
      AND column_name = 'stato'
      AND (column_type LIKE '%DA_VALIDARE%' OR column_type LIKE '%DA_CORREGGERE%')
);

SET @dati = IF(@vecchi_stati > 0,
    'UPDATE certificato_malattia SET stato = ''INVIATO'' WHERE stato IN (''DA_VALIDARE'', ''DA_CORREGGERE'')',
    'SELECT ''stati certificato gia semplificati'' AS esito');
PREPARE aggiornamento FROM @dati;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;

SET @ddl = IF(@vecchi_stati > 0,
    'ALTER TABLE certificato_malattia MODIFY COLUMN stato ENUM(''INVIATO'', ''VALIDATO'', ''RIFIUTATO'') NOT NULL DEFAULT ''INVIATO''',
    'SELECT ''stati certificato gia semplificati'' AS esito');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;
