package com.grupix.campaign;

public enum ScheduleType {
    /** Publica assim que a campanha é criada. */
    NOW,
    /** Publica uma vez, na data e hora escolhidas. */
    ONCE,
    /** Publica a cada {@code repeatEveryMinutes}, a partir da data de início, até a data de fim (se houver). */
    RECURRING,
    /** Sem horário: publica os produtos que aparecem nos grupos acompanhados ({@code sourceGroupIds}). */
    CLONE
}
