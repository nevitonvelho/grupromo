package com.grupix.store;

import java.util.Optional;

/** API de afiliados de uma loja. Falhas saem sempre como {@link StoreException}. */
public interface StoreClient {

    /** Faz uma consulta real e mínima; termina sem erro se as credenciais funcionam. */
    void verify(StoreCredentials credentials);

    StorePage search(StoreCredentials credentials, String keywords, int page);

    /** Produto pela chave ("AMAZON:B0…", "SHOPEE:loja:item"). */
    Optional<StoreProduct> find(StoreCredentials credentials, String key);
}
