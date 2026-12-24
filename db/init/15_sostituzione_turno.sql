-- US13A/B. Una riga per decisione del titolare, anche con zero minuti extra.
-- I piani possono essere ricreati da US06B. Lo storico conserva data e servizio
-- indipendentemente dagli ID tecnici che cambiano al salvataggio del piano.
CREATE TABLE IF NOT EXISTS sostituzione_turno (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    inizio DATETIME NOT NULL,
    fine DATETIME NOT NULL,
    servizio ENUM('PRANZO','CENA') NOT NULL,
    ruolo ENUM('CUOCO','AIUTO_CUOCO','CAMERIERE','LAVAPIATTI') NOT NULL,
    sostituito_id INT UNSIGNED NOT NULL,
    sostituto_id INT UNSIGNED NOT NULL,
    minuti_straordinario INT UNSIGNED NOT NULL,
    autorizzata_da INT UNSIGNED NOT NULL,
    autorizzata_il DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_sostituzione_uscente FOREIGN KEY (sostituito_id) REFERENCES dipendente(id),
    CONSTRAINT fk_sostituzione_entrante FOREIGN KEY (sostituto_id) REFERENCES dipendente(id),
    CONSTRAINT fk_sostituzione_titolare FOREIGN KEY (autorizzata_da) REFERENCES utente(id),
    CONSTRAINT ck_sostituzione_persone CHECK (sostituito_id <> sostituto_id),
    CONSTRAINT ck_sostituzione_durata CHECK (fine > inizio AND minuti_straordinario <= TIMESTAMPDIFF(MINUTE, inizio, fine)),
    INDEX ix_sostituzione_dipendente (sostituto_id, inizio)
) ENGINE=InnoDB;
