package com.grupix.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScheduleTest {

    static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

    static Instant at(String local) {
        return ZonedDateTime.of(java.time.LocalDateTime.parse(local), SP).toInstant();
    }

    @Test
    void windowWithinDayAndAcrossMidnight() {
        SendWindow day = new SendWindow(LocalTime.of(8, 0), LocalTime.of(22, 0), SP);
        assertThat(day.isOpen(at("2026-12-17T08:00"))).isTrue();
        assertThat(day.isOpen(at("2026-12-17T22:00"))).isFalse();
        assertThat(day.nextOpening(at("2026-12-17T23:30"))).isEqualTo(at("2026-12-18T08:00"));
        assertThat(day.nextOpening(at("2026-12-17T06:00"))).isEqualTo(at("2026-12-17T08:00"));

        SendWindow night = new SendWindow(LocalTime.of(20, 0), LocalTime.of(2, 0), SP);
        assertThat(night.isOpen(at("2026-12-17T23:00"))).isTrue();
        assertThat(night.isOpen(at("2026-12-18T01:59"))).isTrue();
        assertThat(night.nextOpening(at("2026-12-18T03:00"))).isEqualTo(at("2026-12-18T20:00"));

        assertThat(new SendWindow(null, null, SP).isOpen(at("2026-12-17T03:00"))).isTrue();
    }

    @Test
    void recurrenceSkipsMissedRunsRespectsWindowAndEnds() {
        Campaign c = new Campaign(UUID.randomUUID(), null);
        c.configure("c", List.of(), Set.of(), Set.of(), Set.of(), null, "x", ScheduleType.RECURRING, at("2026-12-17T09:00"),
                120, at("2026-12-18T12:00"), LocalTime.of(8, 0), LocalTime.of(22, 0), 60);

        // Executou atrasado às 12:30 → próxima às 13:00 (não acumula 11:00)
        c.registerRun(at("2026-12-17T12:30"), SP);
        assertThat(c.getNextRunAt()).isEqualTo(at("2026-12-17T13:00"));
        // 21:00 → 23:00 fica fora da janela → 08:00 do dia seguinte
        c.postponeTo(at("2026-12-17T21:00"));
        c.registerRun(at("2026-12-17T21:00"), SP);
        assertThat(c.getNextRunAt()).isEqualTo(at("2026-12-18T08:00"));
        // Após o término não há próxima execução
        c.postponeTo(at("2026-12-18T11:00"));
        c.registerRun(at("2026-12-18T11:00"), SP);
        assertThat(c.getNextRunAt()).isNull();
        assertThat(c.getRunCount()).isEqualTo(3);
    }

    @Test
    void singleRunHasNoNextRun() {
        Campaign c = new Campaign(UUID.randomUUID(), null);
        c.configure("c", List.of(), Set.of(), Set.of(), Set.of(), null, "x", ScheduleType.ONCE, at("2026-12-17T09:00"),
                null, null, null, null, 60);
        c.registerRun(at("2026-12-17T09:00"), SP);
        assertThat(c.getNextRunAt()).isNull();
    }
}
