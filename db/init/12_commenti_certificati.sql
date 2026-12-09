-- US23: il legame resta anche quando il piano viene risalvato o il malato sostituito.
-- Non si modificano PDF, stati o note preesistenti.
CREATE TABLE IF NOT EXISTS certificato_servizio (
    certificato_id INT UNSIGNED NOT NULL,
    giorno DATE NOT NULL,
    servizio ENUM('PRANZO','CENA') NOT NULL,
    PRIMARY KEY (certificato_id, giorno, servizio),
    CONSTRAINT fk_cs_certificato FOREIGN KEY (certificato_id)
        REFERENCES certificato_malattia(id) ON DELETE CASCADE
) ENGINE=InnoDB;

-- Ogni invio aggiunge una nota: nessuna sovrascrittura dei commenti dei colleghi.
CREATE TABLE IF NOT EXISTS commento_certificato (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    certificato_id INT UNSIGNED NOT NULL,
    autore_id INT UNSIGNED NOT NULL,
    giorno DATE NOT NULL,
    servizio ENUM('PRANZO','CENA') NOT NULL,
    testo VARCHAR(2000) NOT NULL,
    data_invio DATETIME(6) NOT NULL,
    CONSTRAINT fk_commento_servizio FOREIGN KEY (certificato_id, giorno, servizio)
        REFERENCES certificato_servizio(certificato_id, giorno, servizio),
    CONSTRAINT fk_commento_autore FOREIGN KEY (autore_id) REFERENCES dipendente(id),
    CONSTRAINT ck_commento_testo CHECK (CHAR_LENGTH(TRIM(testo)) > 0)
) ENGINE=InnoDB;

-- Recupera i collegamenti ricostruibili dai piani attualmente salvati.
-- Una cena appartiene al suo giorno iniziale, anche se termina dopo mezzanotte.
INSERT INTO certificato_servizio (certificato_id, giorno, servizio)
SELECT DISTINCT c.id, DATE(t.inizio), t.servizio
FROM certificato_malattia c
JOIN richiesta_malattia r ON r.id = c.richiesta_id
JOIN assegnazione_turno a ON a.dipendente_id = r.dipendente_id
JOIN turno t ON t.id = a.turno_id
WHERE DATE(t.inizio) BETWEEN c.data_inizio AND c.data_fine
ON DUPLICATE KEY UPDATE certificato_id = certificato_servizio.certificato_id;
