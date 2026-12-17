package com.grupix.media;

/**
 * Armazenamento do conteúdo dos arquivos. As chaves são geradas pelo sistema
 * ({@code <tenantId>/<uuid>.<ext>}), nunca a partir de dados do cliente.
 * A implementação atual grava no disco do servidor; uma implementação S3/R2 pode substituí-la.
 */
public interface MediaStorage {

    void write(String key, byte[] content);

    byte[] read(String key);

    void delete(String key);
}
