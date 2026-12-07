-- Periodi effettivi condivisi. Le richieste in attesa/rifiutate non entrano qui.
CREATE TABLE IF NOT EXISTS assenza (
    id INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    dipendente_id INT UNSIGNED NOT NULL,
    inizio DATETIME NOT NULL,
    fine DATETIME NOT NULL,
    tipo ENUM('FERIE', 'PERMESSO', 'MALATTIA') NOT NULL,
    riferimento_id INT UNSIGNED NOT NULL,
    CONSTRAINT fk_assenza_dipendente FOREIGN KEY (dipendente_id) REFERENCES dipendente(id) ON DELETE CASCADE,
    CONSTRAINT ck_assenza_periodo CHECK (fine > inizio),
    CONSTRAINT uq_assenza_origine UNIQUE (tipo, riferimento_id),
    INDEX ix_assenza_periodo (dipendente_id, inizio, fine)
) ENGINE=InnoDB;
