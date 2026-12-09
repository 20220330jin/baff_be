package com.sa.baff.service;

import com.sa.baff.domain.FastingRecord;
import com.sa.baff.util.FastingEndStatus;
import com.sa.baff.util.FastingMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** M-048 — 연속은 달성한 날 수 (종료 시각의 날짜 기준) */
class FastingStreakPolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);
    private static final int TARGET_MINUTES = 16 * 60;

    @Test
    @DisplayName("기록이 없으면 0")
    void empty() {
        assertThat(FastingEndPolicy.dayStreak(List.of(), TODAY)).isZero();
    }

    @Test
    @DisplayName("하루에 두 번 달성해도 1일로 센다")
    void twoInOneDay_countsOnce() {
        List<FastingRecord> records = List.of(
                achievedEndingOn(TODAY, 20),
                achievedEndingOn(TODAY, 8));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isEqualTo(1);
    }

    @Test
    @DisplayName("오늘 · 어제 · 그제 달성이면 3일")
    void consecutiveDays() {
        List<FastingRecord> records = List.of(
                achievedEndingOn(TODAY, 9),
                achievedEndingOn(TODAY.minusDays(1), 9),
                achievedEndingOn(TODAY.minusDays(2), 9));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isEqualTo(3);
    }

    @Test
    @DisplayName("오늘 아직 달성 전이면 어제까지 이어진 날로 센다")
    void todayNotYet_countsUntilYesterday() {
        List<FastingRecord> records = List.of(
                achievedEndingOn(TODAY.minusDays(1), 9),
                achievedEndingOn(TODAY.minusDays(2), 9));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isEqualTo(2);
    }

    @Test
    @DisplayName("하루라도 비면 끊긴다 — 마지막 달성이 그제면 0")
    void gap_breaksStreak() {
        List<FastingRecord> records = List.of(
                achievedEndingOn(TODAY.minusDays(2), 9),
                achievedEndingOn(TODAY.minusDays(3), 9));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isZero();
    }

    @Test
    @DisplayName("미달 기록은 끊지 않는다 — 같은 날 다른 달성이 있으면 이어진다")
    void missedRecord_doesNotBreakIfSameDayAchieved() {
        List<FastingRecord> records = List.of(
                achievedEndingOn(TODAY, 9),
                missedEndingOn(TODAY.minusDays(1), 20),
                achievedEndingOn(TODAY.minusDays(1), 8));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isEqualTo(2);
    }

    @Test
    @DisplayName("미달만 있는 날은 달성한 날이 아니다")
    void missedOnlyDay_breaks() {
        List<FastingRecord> records = List.of(
                achievedEndingOn(TODAY, 9),
                missedEndingOn(TODAY.minusDays(1), 9),
                achievedEndingOn(TODAY.minusDays(2), 9));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isEqualTo(1);
    }

    @Test
    @DisplayName("확인 필요 · 미확인 기록은 달성한 날로 치지 않는다")
    void unconfirmed_notCounted() {
        FastingRecord needsCheck = achievedEndingOn(TODAY, 9);
        needsCheck.setEndStatus(FastingEndStatus.NEEDS_CHECK);
        List<FastingRecord> records = List.of(needsCheck, achievedEndingOn(TODAY.minusDays(1), 9));

        assertThat(FastingEndPolicy.dayStreak(records, TODAY)).isEqualTo(1);
    }

    @Test
    @DisplayName("오늘 종료한 달성 기록이 있는지 — 확인된 종료만")
    void achievedOn() {
        FastingRecord unknown = achievedEndingOn(TODAY, 9);
        unknown.setEndStatus(FastingEndStatus.UNKNOWN);

        assertThat(FastingEndPolicy.achievedOn(List.of(achievedEndingOn(TODAY, 0)), TODAY)).isTrue();
        assertThat(FastingEndPolicy.achievedOn(List.of(achievedEndingOn(TODAY.minusDays(1), 23)), TODAY)).isFalse();
        assertThat(FastingEndPolicy.achievedOn(List.of(missedEndingOn(TODAY, 9)), TODAY)).isFalse();
        assertThat(FastingEndPolicy.achievedOn(List.of(unknown), TODAY)).isFalse();
    }

    @Test
    @DisplayName("식사 시각을 어제로 골라 오늘 종료 처리한 달성 기록도 오늘 달성으로 본다 — 결과 화면 보너스가 막히지 않게")
    void achievedOn_recoveredTodayWithYesterdayEndTime() throws Exception {
        FastingRecord recovered = achievedEndingOn(TODAY.minusDays(1), 22);
        Field mod = recovered.getClass().getSuperclass().getDeclaredField("modDateTime");
        mod.setAccessible(true);
        mod.set(recovered, TODAY.atTime(7, 0));

        assertThat(FastingEndPolicy.achievedOn(List.of(recovered), TODAY)).isTrue();
    }

    private FastingRecord achievedEndingOn(LocalDate day, int hour) {
        return endingOn(day, hour, true);
    }

    private FastingRecord missedEndingOn(LocalDate day, int hour) {
        return endingOn(day, hour, false);
    }

    private FastingRecord endingOn(LocalDate day, int hour, boolean completed) {
        LocalDateTime end = day.atTime(hour, 0);
        FastingRecord r = FastingRecord.builder()
                .startTime(end.minusMinutes(TARGET_MINUTES))
                .endTime(end)
                .mode(FastingMode.SIXTEEN_EIGHT)
                .targetHours(16)
                .actualMinutes(TARGET_MINUTES)
                .completed(completed)
                .build();
        r.setEndStatus(FastingEndStatus.CONFIRMED);
        return r;
    }
}
