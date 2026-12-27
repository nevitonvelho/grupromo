package com.grupix.store;

/** Falha ao falar com a loja. A mensagem pode ser exibida ao usuário e nunca contém credenciais. */
public class StoreException extends RuntimeException {

    public enum Reason {
        /** Credenciais recusadas, sem acesso à API ou tag inválida: só o usuário resolve. */
        CREDENTIALS,
        /** Limite de consultas da loja. */
        THROTTLED,
        /** Loja fora do ar, lenta ou com resposta inesperada. */
        UNAVAILABLE
    }

    private final Reason reason;

    public StoreException(Reason reason, String userMessage) {
        super(userMessage);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
