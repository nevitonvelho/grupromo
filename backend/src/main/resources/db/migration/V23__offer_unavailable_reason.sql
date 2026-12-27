-- Por que a oferta saiu das campanhas sozinha (produto esgotado ou que não existe mais na loja).
-- Vazio quando ela está ativa ou foi desativada pelo usuário.
ALTER TABLE offers ADD COLUMN unavailable_reason varchar(200);
