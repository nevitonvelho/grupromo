package com.grupix.whatsapp;

/** Situação da sincronização de grupos de um número. */
public enum GroupSyncStatus {
    /** Os grupos deste número ainda não foram buscados. */
    NEVER,
    /** Busca em andamento (pode levar até alguns minutos). */
    RUNNING,
    /** Última busca concluída com sucesso. */
    DONE,
    /** Última busca falhou; os grupos já conhecidos continuam valendo. */
    FAILED
}
