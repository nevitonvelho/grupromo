-- Só administradores editam os dados do grupo (nome, foto e descrição): permissão separada da de enviar mensagens.
ALTER TABLE group_links ADD COLUMN only_admins_edit boolean NOT NULL DEFAULT true;
