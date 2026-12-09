package com.sa.baff.service;

import com.sa.baff.domain.FastingRecord;
import com.sa.baff.domain.Piece;
import com.sa.baff.domain.RewardConfig;
import com.sa.baff.domain.RewardHistory;
import com.sa.baff.domain.UserB;
import com.sa.baff.domain.UserRewardDaily;
import com.sa.baff.repository.AdWatchEventRepository;
import com.sa.baff.repository.FastingRecordRepository;
import com.sa.baff.repository.PieceRepository;
import com.sa.baff.repository.PieceTransactionRepository;
import com.sa.baff.repository.RewardConfigRepository;
import com.sa.baff.repository.RewardHistoryRepository;
import com.sa.baff.repository.UserRewardDailyRepository;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import com.sa.baff.util.DateTimeUtils;
import com.sa.baff.util.FastingEndStatus;
import com.sa.baff.util.FastingMode;
import com.sa.baff.util.RewardType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** M-048 — 단식 광고 보너스는 오늘 달성한 단식이 있을 때만 준다 */
@ExtendWith(MockitoExtension.class)
class RewardServiceImplFastingAdBonusTest {

    @Mock private AccountLinkedUserResolver accountLinkedUserResolver;
    @Mock private PieceRepository pieceRepository;
    @Mock private PieceTransactionRepository pieceTransactionRepository;
    @Mock private RewardConfigRepository rewardConfigRepository;
    @Mock private RewardHistoryRepository rewardHistoryRepository;
    @Mock private UserRewardDailyRepository userRewardDailyRepository;
    @Mock private AdWatchEventRepository adWatchEventRepository;
    @Mock private FastingRecordRepository fastingRecordRepository;

    @InjectMocks private RewardServiceImpl rewardService;

    private static final Long USER_ID = 42L;
    private static final String SOCIAL_ID = "toss_42";
    private static final int TARGET_HOURS = 16;
    private UserB user;

    @BeforeEach
    void setUp() throws Exception {
        user = new UserB("user@toss.im", "tester", "img", SOCIAL_ID, "toss", "TOSS");
        Field f = UserB.class.getDeclaredField("id");
        f.setAccessible(true);
        f.set(user, USER_ID);
        lenient().when(accountLinkedUserResolver.resolveActiveUserBySocialId(SOCIAL_ID))
                .thenReturn(Optional.of(user));
    }

    @Test
    @DisplayName("단식 기록이 없으면 거절하고 지급하지 않는다")
    void noRecord_rejected() {
        givenRecords();

        assertThatThrownBy(() -> rewardService.grantFastingAdBonus(SOCIAL_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("오늘 단식 목표를 달성하면 보너스를 받을 수 있어요.");
        verify(rewardHistoryRepository, never()).save(any(RewardHistory.class));
    }

    @Test
    @DisplayName("어제 달성한 기록뿐이면 거절")
    void onlyYesterday_rejected() {
        givenRecords(record(todayAt().minusDays(1), true, FastingEndStatus.CONFIRMED));

        assertThatThrownBy(() -> rewardService.grantFastingAdBonus(SOCIAL_ID))
                .isInstanceOf(IllegalStateException.class);
        verify(rewardHistoryRepository, never()).save(any(RewardHistory.class));
    }

    @Test
    @DisplayName("오늘 종료했어도 미달이거나 종료 시각 미확인이면 거절")
    void todayButMissedOrUnknown_rejected() {
        givenRecords(
                record(todayAt(), false, FastingEndStatus.CONFIRMED),
                record(todayAt(), true, FastingEndStatus.UNKNOWN));

        assertThatThrownBy(() -> rewardService.grantFastingAdBonus(SOCIAL_ID))
                .isInstanceOf(IllegalStateException.class);
        verify(rewardHistoryRepository, never()).save(any(RewardHistory.class));
    }

    @Test
    @DisplayName("오늘 달성한 단식이 있으면 지급한다")
    void achievedToday_granted() {
        givenRecords(record(todayAt(), true, FastingEndStatus.CONFIRMED));
        when(rewardConfigRepository.findActiveConfigs(RewardType.FASTING_AD_BONUS)).thenReturn(List.of(adBonusConfig()));
        when(userRewardDailyRepository.findByUserIdAndRewardDateAndRewardType(
                USER_ID, LocalDate.now(), RewardType.FASTING_AD_BONUS)).thenReturn(Optional.empty());
        when(userRewardDailyRepository.save(any(UserRewardDaily.class))).thenAnswer(inv -> inv.getArgument(0));
        when(pieceRepository.findByUser(user)).thenReturn(Optional.of(new Piece(user)));

        assertThat(rewardService.grantFastingAdBonus(SOCIAL_ID).getEarnedGrams()).isEqualTo(1);
        verify(rewardHistoryRepository).save(any(RewardHistory.class));
    }

    private void givenRecords(FastingRecord... records) {
        when(fastingRecordRepository.findByUserAndDelYnOrderByStartTimeDesc(user, 'N')).thenReturn(List.of(records));
    }

    /** 오늘 KST 0시 30분 — 테스트가 언제 돌든 「오늘」 안에 든다 */
    private LocalDateTime todayAt() {
        return DateTimeUtils.now().toLocalDate().atTime(0, 30);
    }

    private FastingRecord record(LocalDateTime end, boolean completed, FastingEndStatus status) {
        FastingRecord r = FastingRecord.builder().user(user)
                .startTime(end.minusHours(TARGET_HOURS)).endTime(end)
                .mode(FastingMode.SIXTEEN_EIGHT).targetHours(TARGET_HOURS)
                .actualMinutes(TARGET_HOURS * 60).completed(completed).build();
        r.setEndStatus(status);
        return r;
    }

    private RewardConfig adBonusConfig() {
        RewardConfig c = new RewardConfig();
        c.setRewardType(RewardType.FASTING_AD_BONUS);
        c.setAmount(1);
        c.setProbability(100);
        c.setIsFixed(true);
        c.setEnabled(true);
        c.setDailyLimit(1);
        return c;
    }
}
