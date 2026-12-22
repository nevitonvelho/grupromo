package com.grupix.campaign;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Janela diária em que a campanha pode publicar (ex.: 08:00–22:00, horário de Brasília).
 * Se o início for maior que o fim, a janela atravessa a meia-noite (ex.: 20:00–02:00).
 * Sem janela ({@code start == null}), qualquer horário é permitido.
 */
public record SendWindow(LocalTime start, LocalTime end, ZoneId zone) {

    public boolean isOpen(Instant at) {
        if (start == null) {
            return true;
        }
        LocalTime t = at.atZone(zone).toLocalTime();
        if (start.isBefore(end)) {
            return !t.isBefore(start) && t.isBefore(end);
        }
        return !t.isBefore(start) || t.isBefore(end);
    }

    /** O próprio instante, se a janela estiver aberta; senão, a próxima abertura. */
    public Instant nextOpening(Instant at) {
        if (isOpen(at)) {
            return at;
        }
        ZonedDateTime z = at.atZone(zone);
        LocalDate day = z.toLocalDate();
        ZonedDateTime candidate = day.atTime(start).atZone(zone);
        if (!candidate.isAfter(z)) {
            candidate = day.plusDays(1).atTime(start).atZone(zone);
        }
        return candidate.toInstant();
    }
}
