package com.sa.baff.service;

import com.sa.baff.domain.Goals;
import com.sa.baff.domain.UserB;
import com.sa.baff.repository.GoalsRepository;
import com.sa.baff.repository.WeightRepository;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** M-049 — 목표 삭제는 로그인 사용자 본인 목표만 */
@ExtendWith(MockitoExtension.class)
class GoalsServiceImplDeleteTest {

    @Mock private GoalsRepository goalsRepository;
    @Mock private AccountLinkedUserResolver accountLinkedUserResolver;
    @Mock private WeightRepository weightRepository;

    @InjectMocks private GoalsServiceImpl goalsService;

    private static final String SOCIAL_ID = "toss_42";
    private static final Long GOAL_ID = 7L;

    @Test
    @DisplayName("본인 목표면 삭제한다")
    void deletesOwnGoal() {
        UserB user = mock(UserB.class);
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(SOCIAL_ID)).thenReturn(Optional.of(user));
        when(goalsRepository.findByIdAndUser(GOAL_ID, user)).thenReturn(Optional.of(mock(Goals.class)));

        goalsService.deleteGoal(GOAL_ID, SOCIAL_ID);

        verify(goalsRepository).deleteGoals(GOAL_ID);
    }

    @Test
    @DisplayName("남의 목표면 삭제하지 않고 거부한다")
    void rejectsOthersGoal() {
        UserB user = mock(UserB.class);
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(SOCIAL_ID)).thenReturn(Optional.of(user));
        when(goalsRepository.findByIdAndUser(GOAL_ID, user)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> goalsService.deleteGoal(GOAL_ID, SOCIAL_ID))
                .isInstanceOf(EntityNotFoundException.class);
        verify(goalsRepository, never()).deleteGoals(anyLong());
    }

    @Test
    @DisplayName("로그인하지 않았으면 거부한다")
    void rejectsAnonymous() {
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(null)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> goalsService.deleteGoal(GOAL_ID, null))
                .isInstanceOf(EntityNotFoundException.class);
        verify(goalsRepository, never()).deleteGoals(anyLong());
    }
}
