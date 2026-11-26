-- Selecione o banco existente ao abrir o cliente mysql. Execute com os servidores parados.
CREATE TABLE IF NOT EXISTS controle_contas (
    id TINYINT UNSIGNED NOT NULL PRIMARY KEY,
    CONSTRAINT ck_controle_contas_unico CHECK (id = 1)
) ENGINE=InnoDB;
INSERT IGNORE INTO controle_contas (id) VALUES (1);
