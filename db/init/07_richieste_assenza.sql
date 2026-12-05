CREATE TABLE IF NOT EXISTS richiesta_assenza (
    id INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    dipendente_id INT UNSIGNED NOT NULL,
    tipo ENUM('FERIE', 'PERMESSO') NOT NULL,
    inizio DATETIME NOT NULL,
    fine DATETIME NOT NULL,
    motivo VARCHAR(1000) NOT NULL DEFAULT '',
    stato ENUM('IN_ATTESA', 'APPROVATA', 'RIFIUTATA') NOT NULL DEFAULT 'IN_ATTESA',
    nota_valutazione VARCHAR(1000) NOT NULL DEFAULT '',
    creata_il DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    valutata_il DATETIME NULL,
    valutata_da INT UNSIGNED NULL,
    CONSTRAINT fk_richiesta_assenza_dipendente FOREIGN KEY (dipendente_id) REFERENCES dipendente(id) ON DELETE CASCADE,
    CONSTRAINT fk_richiesta_assenza_valutatore FOREIGN KEY (valutata_da) REFERENCES utente(id),
    CONSTRAINT ck_richiesta_assenza_periodo CHECK (fine > inizio),
    INDEX ix_richiesta_assenza_dipendente (dipendente_id, stato)
) ENGINE=InnoDB;
