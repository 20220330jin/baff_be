package com.sa.baff.service;

import com.sa.baff.domain.UserB;
import com.sa.baff.domain.Weight;
import com.sa.baff.model.vo.WeightVO;
import com.sa.baff.repository.GoalsRepository;
import com.sa.baff.repository.WeightRepository;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import com.sa.baff.util.DateTimeUtils;
import com.sa.baff.util.MissionType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** M-050 — 미래 날짜 거부, 미션은 오늘 새 기록만 */
@ExtendWith(MockitoExtension.class)
class WeightServiceImplRecordTest {

    @Mock private WeightRepository weightRepository;
    @Mock private AccountLinkedUserResolver accountLinkedUserResolver;
    @Mock private GoalsRepository goalsRepository;
    @Mock private MissionService missionService;

    @InjectMocks private WeightServiceImpl weightService;

    private static final String SOCIAL_ID = "toss_42";
    private static final Long USER_ID = 42L;
    private UserB user;

    @BeforeEach
    void setUp() {
        user = mock(UserB.class);
        lenient().when(user.getId()).thenReturn(USER_ID);
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(SOCIAL_ID)).thenReturn(Optional.of(user));
    }

    private WeightVO.recordWeight param(int daysAgo) {
        WeightVO.recordWeight p = new WeightVO.recordWeight();
        p.setWeight(70.0);
        p.setRecordDate(today().minusDays(daysAgo).atStartOfDay());
        return p;
    }

    private static LocalDate today() {
        return DateTimeUtils.now().toLocalDate();
    }

    private void stubNoExisting() {
        when(weightRepository.findByUserAndRecordDateBetween(any(), any(), any())).thenReturn(Optional.empty());
        when(weightRepository.save(any(Weight.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    @Test
    @DisplayName("오늘 새 기록이면 저장하고 이번 주 미션을 올린다")
    void todayNewRecordIncrementsMission() {
        stubNoExisting();

        weightService.recordWeight(param(0), SOCIAL_ID);

        verify(weightRepository).save(any(Weight.class));
        verify(missionService).incrementMissionProgress(USER_ID, MissionType.WEEKLY_WEIGHT_LOG);
    }

    @Test
    @DisplayName("어제 보충 기록은 저장하지만 미션은 올리지 않는다")
    void yesterdayBackfillSkipsMission() {
        stubNoExisting();

        weightService.recordWeight(param(1), SOCIAL_ID);

        verify(weightRepository).save(any(Weight.class));
        verify(missionService, never()).incrementMissionProgress(any(), any());
    }

    @Test
    @DisplayName("과거 날짜는 저장하되 미션은 올리지 않는다 (웹 날짜 선택)")
    void olderDateSavedWithoutMission() {
        stubNoExisting();

        weightService.recordWeight(param(5), SOCIAL_ID);

        verify(weightRepository).save(any(Weight.class));
        verify(missionService, never()).incrementMissionProgress(any(), any());
    }

    @Test
    @DisplayName("미래 날짜는 거부한다")
    void rejectsFuture() {
        assertThatThrownBy(() -> weightService.recordWeight(param(-1), SOCIAL_ID))
                .isInstanceOf(IllegalArgumentException.class);
        verify(weightRepository, never()).save(any());
    }
}
