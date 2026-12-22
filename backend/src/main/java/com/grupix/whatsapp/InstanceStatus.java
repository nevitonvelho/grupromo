package com.grupix.whatsapp;

/** Situação de um número de WhatsApp no Grupromo. */
public enum InstanceStatus {
    /** Criado; QR Code ainda não solicitado. */
    PENDING,
    /** Aguardando leitura do QR Code. */
    CONNECTING,
    /** Conectado e apto a publicar. */
    CONNECTED,
    /** Desconectado (pelo usuário, pelo celular ou por queda). */
    DISCONNECTED,
    /**
     * O WhatsApp bloqueou ou restringiu o número. Publicações devem ser pausadas;
     * o sistema NÃO tenta contornar usando outro número.
     */
    RESTRICTED
}
