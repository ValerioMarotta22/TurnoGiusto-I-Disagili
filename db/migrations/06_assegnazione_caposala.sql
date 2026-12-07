-- US22: eseguire sul database esistente, senza ricreare il volume Docker.
-- Non modifica piani, turni o dipendenti. I vecchi piani restano senza incarichi.
CREATE TABLE IF NOT EXISTS assegnazione_caposala (
    piano_id INT UNSIGNED NOT NULL,
    giorno DATE NOT NULL,
    servizio ENUM('PRANZO', 'CENA') NOT NULL,
    dipendente_id INT UNSIGNED NOT NULL,
    confermato BOOLEAN NOT NULL DEFAULT FALSE,
    PRIMARY KEY (piano_id, giorno, servizio),
    CONSTRAINT fk_caposala_piano FOREIGN KEY (piano_id) REFERENCES piano(id) ON DELETE CASCADE,
    CONSTRAINT fk_caposala_dipendente FOREIGN KEY (dipendente_id) REFERENCES dipendente(id) ON DELETE CASCADE,
    CONSTRAINT ck_caposala_confermato CHECK (confermato IN (0, 1))
) ENGINE=InnoDB;
