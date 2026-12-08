-- US17: una richiesta raggruppa il certificato iniziale
-- e gli eventuali certificati di proroga.
-- Gli stati di controllo saranno integrati successivamente.
-- Eseguire una sola volta sul database esistente, dopo la revisione.

CREATE TABLE richiesta_malattia (
    id INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    dipendente_id INT UNSIGNED NOT NULL,
    titolo VARCHAR(200) NOT NULL,
    data_invio DATETIME(6) NOT NULL,

    -- Evita che la cancellazione del dipendente elimini il suo storico.
    CONSTRAINT fk_richiesta_malattia_dipendente
        FOREIGN KEY (dipendente_id)
        REFERENCES dipendente(id)
        ON DELETE RESTRICT,

    INDEX idx_richiesta_malattia_dipendente (
        dipendente_id, data_invio, id
    )
) ENGINE=InnoDB;

-- Ogni documento conserva il proprio periodo e contenuto.
-- Una proroga aggiunge una riga senza sostituire le precedenti.

CREATE TABLE certificato_malattia (
    id INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    richiesta_id INT UNSIGNED NOT NULL,
    data_inizio DATE NOT NULL,
    data_fine DATE NOT NULL,
    nome_file VARCHAR(255) NOT NULL,
    contenuto_pdf MEDIUMBLOB NOT NULL,
    stato ENUM('INVIATO', 'DA_CORREGGERE', 'DA_VALIDARE', 'VALIDATO', 'RIFIUTATO') NOT NULL DEFAULT 'INVIATO',
    nota_caposala VARCHAR(2000) NULL,
    data_invio DATETIME(6) NOT NULL,

    -- La richiesta non puo essere eliminata lasciando documenti scollegati.
    CONSTRAINT fk_certificato_malattia_richiesta
        FOREIGN KEY (richiesta_id)
        REFERENCES richiesta_malattia(id)
        ON DELETE RESTRICT,

    -- Gli estremi del periodo sono inclusivi: anche un solo giorno e valido.
    CONSTRAINT ck_certificato_malattia_periodo
        CHECK (data_fine >= data_inizio),

    -- Stesso limite del service: da un byte a 5 MiB compresi.
    -- Questo vincolo misura il contenuto, non verifica il formato PDF.
    CONSTRAINT ck_certificato_malattia_dimensione
        CHECK (
            OCTET_LENGTH(contenuto_pdf)
            BETWEEN 1 AND 5242880
        ),

    INDEX idx_certificato_malattia_richiesta (
        richiesta_id, data_invio, id
    )
) ENGINE=InnoDB;
