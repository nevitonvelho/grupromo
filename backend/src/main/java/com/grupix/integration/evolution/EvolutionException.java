package com.grupix.integration.evolution;

/** Falha de comunicação ou erro retornado pela Evolution API. */
public class EvolutionException extends RuntimeException {

    private final int status;

    public EvolutionException(int status, String message) {
        super(message);
        this.status = status;
    }

    /** Status HTTP retornado pela Evolution, ou 0 se não houve resposta (timeout, conexão recusada). */
    public int getStatus() {
        return status;
    }

    public boolean isNotFound() {
        return status == 404;
    }
}
