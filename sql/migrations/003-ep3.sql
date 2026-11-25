-- Selecione o banco existente ao abrir o cliente mysql. Compatível com MySQL e MariaDB.
-- A EP-2 já contém as tabelas de salas, slots, reservas e sessões.
-- Acrescenta somente o índice utilizado na consulta periódica de sessões ativas.
SET @ep3_ddl = IF(
    EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = 'sessoes'
          AND index_name = 'idx_sessoes_ultimo_uso'
    ),
    'SELECT ''Indice de sessoes ja presente'' AS migracao',
    'CREATE INDEX idx_sessoes_ultimo_uso ON sessoes (ultimo_uso)'
);
PREPARE ep3_migracao FROM @ep3_ddl;
EXECUTE ep3_migracao;
DEALLOCATE PREPARE ep3_migracao;
