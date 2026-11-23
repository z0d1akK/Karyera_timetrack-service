package com.zodiakk.timetrackservice.common.time;

import com.zodiakk.timetrackservice.common.exception.ConflictException;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class Periods {

    public static final long MAX_RANGE_DAYS = 366;

    private Periods() {
    }

    public static void requireWeek(LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart == null || periodEnd == null
                || periodStart.getDayOfWeek() != DayOfWeek.MONDAY
                || !periodEnd.equals(periodStart.plusDays(6))) {
            throw new ConflictException("Отчётный период должен быть неделей с понедельника по воскресенье");
        }
    }

    public static void requireRange(LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
            throw new ConflictException("Окончание периода не может быть раньше начала");
        }

        if (ChronoUnit.DAYS.between(periodStart, periodEnd) > MAX_RANGE_DAYS) {
            throw new ConflictException("Период не может быть длиннее 366 дней");
        }
    }

    public static void requireOptionalRange(LocalDate periodStart, LocalDate periodEnd) {
        if (periodStart == null || periodEnd == null) {
            return;
        }

        requireRange(periodStart, periodEnd);
    }

    public static LocalDate[] plannedBounds(
            LocalDate periodStart,
            LocalDate periodEnd,
            LocalDate scheduleFrom,
            LocalDate today
    ) {
        return workloadRange(periodStart, periodEnd, scheduleFrom, null, null, today);
    }

    public static LocalDate[] workloadRange(
            LocalDate periodStart,
            LocalDate periodEnd,
            LocalDate scheduleFrom,
            LocalDate dataMin,
            LocalDate dataMax,
            LocalDate today
    ) {
        if (periodStart != null && periodEnd != null) {
            return new LocalDate[] {periodStart, periodEnd};
        }

        LocalDate from = periodStart != null ? periodStart : earliest(scheduleFrom, dataMin);
        LocalDate to = periodEnd != null ? periodEnd : latest(today, dataMax);

        if (from == null || to == null || to.isBefore(from)) {
            return null;
        }

        if (ChronoUnit.DAYS.between(from, to) > MAX_RANGE_DAYS) {
            if (periodStart == null) {
                from = to.minusDays(MAX_RANGE_DAYS);
            } else {
                to = from.plusDays(MAX_RANGE_DAYS);
            }
        }

        return new LocalDate[] {from, to};
    }

    private static LocalDate earliest(LocalDate left, LocalDate right) {
        if (left == null) {
            return right;
        }
        if (right == null || left.isBefore(right)) {
            return left;
        }
        return right;
    }

    private static LocalDate latest(LocalDate left, LocalDate right) {
        if (left == null) {
            return right;
        }
        if (right == null || left.isAfter(right)) {
            return left;
        }
        return right;
    }
}
