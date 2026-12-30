package com.grupix.store;

/**
 * Credenciais de uma empresa em uma loja, já decifradas (só em memória).
 *
 * @param id         Credential ID (Amazon) ou App ID (Shopee); fixo no Mercado Livre
 * @param secret     chave secreta; no Mercado Livre, os cookies da sessão ("nome=valor; nome=valor")
 * @param version    versão da credencial da Amazon ("3.1"); {@code null} na Shopee
 * @param partnerTag tag de associado da Amazon; {@code null} na Shopee
 */
public record StoreCredentials(String id, String secret, String version, String partnerTag) {

    @Override
    public String toString() {
        return "StoreCredentials[***]";
    }
}
