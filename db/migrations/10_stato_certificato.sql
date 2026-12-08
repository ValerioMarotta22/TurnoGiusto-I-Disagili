-- US17/US23/US15: aggiornamento conservativo per chi aveva gia applicato
-- la vecchia 07_richieste_malattia.sql senza stato e nota.
-- Richiede certificato_malattia esistente. Su schema nuovo e una no-op.
-- I documenti esistenti vengono inizializzati a INVIATO, senza validazione implicita.
SET @colonna_presente = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'certificato_malattia'
      AND column_name = 'stato'
);
SET @ddl = IF(@colonna_presente = 0,
    'ALTER TABLE certificato_malattia ADD COLUMN stato ENUM(''INVIATO'', ''DA_CORREGGERE'', ''DA_VALIDARE'', ''VALIDATO'', ''RIFIUTATO'') NOT NULL DEFAULT ''INVIATO''',
    'SELECT ''stato gia presente'' AS esito');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;

SET @colonna_presente = (
    SELECT COUNT(*) FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'certificato_malattia'
      AND column_name = 'nota_caposala'
);
SET @ddl = IF(@colonna_presente = 0,
    'ALTER TABLE certificato_malattia ADD COLUMN nota_caposala VARCHAR(2000) NULL',
    'SELECT ''nota_caposala gia presente'' AS esito');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;
