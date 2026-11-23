package com.zodiakk.timetrackservice.common.time;

import com.zodiakk.timetrackservice.common.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PeriodsTest {

    @Test
    void rejectsMissingOrTooLongRanges() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        assertThrows(ConflictException.class, () -> Periods.requireWeek(null, start));
        assertThrows(ConflictException.class, () -> Periods.requireRange(null, start));
        assertThrows(ConflictException.class, () -> Periods.requireRange(start, start.plusDays(400)));
        assertDoesNotThrow(() -> Periods.requireRange(start, start.plusDays(10)));
        assertDoesNotThrow(() -> Periods.requireWeek(LocalDate.of(2026, 10, 19), LocalDate.of(2026, 10, 25)));
        assertDoesNotThrow(() -> Periods.requireOptionalRange(null, start));
        assertDoesNotThrow(() -> Periods.requireOptionalRange(start, null));
        assertDoesNotThrow(() -> Periods.requireOptionalRange(null, null));
        assertThrows(ConflictException.class, () -> Periods.requireOptionalRange(start, start.plusDays(400)));
    }

    @Test
    void openEndedPlanUsesScheduleStartAndToday() {
        LocalDate assigned = LocalDate.of(2026, 10, 1);
        LocalDate today = LocalDate.of(2026, 11, 23);
        LocalDate monthStart = LocalDate.of(2026, 11, 1);

        LocalDate[] allTime = Periods.plannedBounds(null, null, assigned, today);
        LocalDate[] thisMonth = Periods.plannedBounds(monthStart, today, assigned, today);

        assertArrayEquals(new LocalDate[] {assigned, today}, allTime);
        assertArrayEquals(new LocalDate[] {monthStart, today}, thisMonth);
        assertArrayEquals(
                new LocalDate[] {LocalDate.of(2026, 9, 1), today},
                Periods.workloadRange(null, null, assigned, LocalDate.of(2026, 9, 1), today, today)
        );
    }
}
