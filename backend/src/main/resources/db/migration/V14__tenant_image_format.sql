-- Formato das imagens das ofertas no envio: quadrada com fundo branco (padrão), quadrada cortada ou original.
ALTER TABLE tenants
    ADD COLUMN image_format varchar(20) NOT NULL DEFAULT 'SQUARE_FIT',
    ADD CONSTRAINT ck_tenants_image_format CHECK (image_format IN ('SQUARE_FIT', 'SQUARE_CROP', 'ORIGINAL'));
