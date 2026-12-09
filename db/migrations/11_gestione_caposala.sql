-- US23: codice stabile per dipendente, giorno e servizio.
-- Non si collega all'ID del piano: il salvataggio US06B lo elimina e lo ricrea.
-- L'esistenza del codice NON autorizza da sola l'accesso: il repository verifica
-- sempre incarico confermato e presenza attuale nel servizio.
-- Nessuna cancellazione o modifica dei dati gia presenti.
CREATE TABLE IF NOT EXISTS codice_servizio_caposala (
    codice CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    dipendente_id INT UNSIGNED NOT NULL,
    giorno DATE NOT NULL,
    servizio ENUM('PRANZO', 'CENA') NOT NULL,
    PRIMARY KEY (codice),
    CONSTRAINT uq_codice_caposala_servizio UNIQUE (dipendente_id, giorno, servizio),
    CONSTRAINT fk_codice_caposala_dipendente FOREIGN KEY (dipendente_id)
        REFERENCES dipendente(id) ON DELETE CASCADE,
    CONSTRAINT ck_codice_caposala_formato CHECK (codice REGEXP '^[0-9A-F]{32}$')
) ENGINE=InnoDB;
