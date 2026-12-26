-- US16. Non ricostruire gli incarichi passati a partire dal piano corrente.
-- Controlli separati per consentire anche la ripresa dopo un aggiornamento parziale.
SET @ddl = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'richiesta_scambio'
      AND column_name = 'richiedente_caposala'
), 'DO 0', 'ALTER TABLE richiesta_scambio ADD COLUMN richiedente_caposala BOOLEAN NULL');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;

SET @ddl = IF(EXISTS (
    SELECT 1 FROM information_schema.columns
    WHERE table_schema = DATABASE() AND table_name = 'richiesta_scambio'
      AND column_name = 'destinatario_caposala'
), 'DO 0', 'ALTER TABLE richiesta_scambio ADD COLUMN destinatario_caposala BOOLEAN NULL');
PREPARE aggiornamento FROM @ddl;
EXECUTE aggiornamento;
DEALLOCATE PREPARE aggiornamento;
