-- Participantes de cada grupo ativo ao fim de cada dia (horário de Brasília), para acompanhar o crescimento.
CREATE TABLE group_member_days (
    group_id uuid    NOT NULL REFERENCES whatsapp_groups (id) ON DELETE CASCADE,
    day      date    NOT NULL,
    members  integer NOT NULL,
    PRIMARY KEY (group_id, day)
);

-- A contagem chega por vários caminhos (sincronização, webhook, conferência das campanhas, links de convite):
-- o gatilho registra todos. No mesmo dia vale a última.
CREATE FUNCTION record_group_members() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO group_member_days (group_id, day, members)
    VALUES (NEW.id, (now() AT TIME ZONE 'America/Sao_Paulo')::date, NEW.participants_count)
    ON CONFLICT (group_id, day) DO UPDATE SET members = excluded.members
     WHERE group_member_days.members <> excluded.members;
    RETURN NULL;
END $$;

CREATE TRIGGER trg_whatsapp_groups_members
    AFTER INSERT OR UPDATE OF participants_count, active ON whatsapp_groups
    FOR EACH ROW WHEN (NEW.active AND NEW.participants_count IS NOT NULL)
    EXECUTE FUNCTION record_group_members();

INSERT INTO group_member_days (group_id, day, members)
SELECT id, (now() AT TIME ZONE 'America/Sao_Paulo')::date, participants_count
  FROM whatsapp_groups WHERE active AND participants_count IS NOT NULL;
