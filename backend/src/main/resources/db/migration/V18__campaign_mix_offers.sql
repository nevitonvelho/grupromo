-- Sortido: espalha na fila os produtos parecidos e as ofertas da mesma loja.
ALTER TABLE campaigns ADD COLUMN mix_offers boolean NOT NULL DEFAULT true;
