-- Participantes iniciais escolhidos pelo cliente (antes: todos os outros números conectados, como admins).
ALTER TABLE group_links
    ADD COLUMN participant_instance_ids varchar(800) NOT NULL DEFAULT '',
    ADD COLUMN promote_participants     boolean      NOT NULL DEFAULT false;

-- Links existentes mantêm os mesmos números como participantes, mas sem virar administradores.
UPDATE group_links l
   SET participant_instance_ids = coalesce((
           SELECT string_agg(i.id::text, ',' ORDER BY i.created_at)
             FROM whatsapp_instances i
            WHERE i.tenant_id = l.tenant_id AND i.id <> l.instance_id), '');
