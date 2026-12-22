-- Numeração dos grupos da sequência: posição do número no nome e número inicial.
ALTER TABLE group_links
    ADD COLUMN number_position varchar(10) NOT NULL DEFAULT 'SUFFIX',
    ADD COLUMN start_seq       integer     NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_group_links_number_position CHECK (number_position IN ('PREFIX', 'SUFFIX')),
    ADD CONSTRAINT ck_group_links_start_seq CHECK (start_seq BETWEEN 1 AND 9999);
