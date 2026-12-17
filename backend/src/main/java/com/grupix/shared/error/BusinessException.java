package com.grupix.shared.error;

import org.springframework.http.HttpStatus;

/**
 * Exceção de regra de negócio com mensagem segura para exibir ao usuário final.
 * O {@code code} é estável e pode ser usado pelo frontend para tratamento específico.
 */
public class BusinessException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public BusinessException(HttpStatus status, String code, String userMessage) {
        super(userMessage);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
