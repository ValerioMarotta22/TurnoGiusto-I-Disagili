-- US14 conserva le due assegnazioni originali anche se il piano viene rigenerato.
-- US12 prende in carico solo le richieste accettate dal collega.
CREATE TABLE IF NOT EXISTS richiesta_scambio (
    id INT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    richiedente_id INT UNSIGNED NOT NULL,
    destinatario_id INT UNSIGNED NOT NULL,
    servizio_richiedente ENUM('PRANZO','CENA') NOT NULL,
    ruolo_richiedente ENUM('CUOCO','AIUTO_CUOCO','CAMERIERE','LAVAPIATTI') NOT NULL,
    inizio_richiedente DATETIME NOT NULL,
    fine_richiedente DATETIME NOT NULL,
    servizio_destinatario ENUM('PRANZO','CENA') NOT NULL,
    ruolo_destinatario ENUM('CUOCO','AIUTO_CUOCO','CAMERIERE','LAVAPIATTI') NOT NULL,
    inizio_destinatario DATETIME NOT NULL,
    fine_destinatario DATETIME NOT NULL,
    stato ENUM('IN_ATTESA_COLLEGA','RIFIUTATO_COLLEGA','IN_ATTESA_CAPOSALA',
               'IN_ATTESA_TITOLARE','APPROVATO','RIFIUTATO','SCADUTO','ANNULLATO')
               NOT NULL DEFAULT 'IN_ATTESA_COLLEGA',
    data_richiesta DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    motivazione TEXT,
    responsabile_id INT UNSIGNED,
    data_decisione DATETIME,
    motivazione_rifiuto TEXT,
    avvisi_confermati TEXT,
    -- NULL identifica gli incarichi non registrati dalle versioni precedenti.
    richiedente_caposala BOOLEAN NULL,
    destinatario_caposala BOOLEAN NULL,
    INDEX ix_scambio_coda (stato, data_richiesta),
    FOREIGN KEY (richiedente_id) REFERENCES dipendente(id),
    FOREIGN KEY (destinatario_id) REFERENCES dipendente(id),
    FOREIGN KEY (responsabile_id) REFERENCES utente(id),
    CHECK (richiedente_id <> destinatario_id),
    CHECK (fine_richiedente > inizio_richiedente AND fine_destinatario > inizio_destinatario),
    CHECK (stato NOT IN ('APPROVATO','RIFIUTATO') OR
        (responsabile_id IS NOT NULL AND data_decisione IS NOT NULL AND data_decisione >= data_richiesta)),
    CHECK (stato <> 'RIFIUTATO' OR CHAR_LENGTH(TRIM(COALESCE(motivazione_rifiuto,''))) > 0)
) ENGINE=InnoDB;
