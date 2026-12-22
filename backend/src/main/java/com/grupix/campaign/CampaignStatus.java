package com.grupix.campaign;

public enum CampaignStatus {
    /** Salva sem publicar, possivelmente incompleta (ex.: sem ofertas). */
    DRAFT,
    /** Agendada ou em execução. */
    ACTIVE,
    /** Pausada pelo usuário ou automaticamente (ex.: número restringido). */
    PAUSED,
    /** Todas as execuções terminaram. */
    COMPLETED,
    /** Cancelada pelo usuário; publicações pendentes foram canceladas. */
    CANCELLED
}
