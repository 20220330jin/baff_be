package com.sa.baff.service;

import com.sa.baff.domain.Piece;
import com.sa.baff.domain.Review;
import com.sa.baff.domain.RewardHistory;
import com.sa.baff.domain.UserB;
import com.sa.baff.domain.UserRewardDaily;
import com.sa.baff.domain.Weight;
import com.sa.baff.repository.*;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import com.sa.baff.util.DateTimeUtils;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** M-049 — 체중 · 리뷰 보상은 넘어온 ID 가 본인의 것(체중은 오늘 기록)일 때만 */
@ExtendWith(MockitoExtension.class)
class RewardServiceImplOwnershipTest {

    @Mock private AccountLinkedUserResolver accountLinkedUserResolver;
    @Mock private PieceRepository pieceRepository;
    @Mock private PieceTransactionRepository pieceTransactionRepository;
    @Mock private RewardConfigRepository rewardConfigRepository;
    @Mock private RewardHistoryRepository rewardHistoryRepository;
    @Mock private UserRewardDailyRepository userRewardDailyRepository;
    @Mock private UserRewardWeeklyRepository userRewardWeeklyRepository;
    @Mock private AdWatchEventRepository adWatchEventRepository;
    @Mock private FastingRecordRepository fastingRecordRepository;
    @Mock private WeightRepository weightRepository;
    @Mock private ReviewRepository reviewRepository;

    @InjectMocks private RewardServiceImpl rewardService;

    private static final String SOCIAL_ID = "toss_42";
    private static final Long USER_ID = 42L;
    private static final Long OTHER_USER_ID = 99L;
    private static final Long WEIGHT_ID = 5L;
    private static final Long REVIEW_ID = 8L;

    private UserB user;

    @BeforeEach
    void setUp() {
        user = mock(UserB.class);
        lenient().when(user.getId()).thenReturn(USER_ID);
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(SOCIAL_ID)).thenReturn(Optional.of(user));
    }

    private Weight weightOf(Long ownerId, int daysAgo) {
        UserB owner = mock(UserB.class);
        when(owner.getId()).thenReturn(ownerId);
        Weight w = mock(Weight.class);
        lenient().when(w.getUser()).thenReturn(owner);
        lenient().when(w.getDelYn()).thenReturn('N');
        lenient().when(w.getRecordDate()).thenReturn(DateTimeUtils.now().toLocalDate().minusDays(daysAgo).atStartOfDay());
        return w;
    }

    @Test
    @DisplayName("없는 체중 기록 번호면 보상하지 않는다")
    void weightRewardRejectsMissingWeight() {
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID))
                .isInstanceOf(EntityNotFoundException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("남의 체중 기록이면 보상하지 않는다")
    void weightRewardRejectsOthersWeight() {
        Weight w = weightOf(OTHER_USER_ID, 0);
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));

        assertThatThrownBy(() -> rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID))
                .isInstanceOf(EntityNotFoundException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("이틀 전 이전 기록이면 보상하지 않는다 (자정 경계용 어제까지만 허용)")
    void weightRewardRejectsPastWeight() {
        Weight w = weightOf(USER_ID, 2);
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));

        assertThatThrownBy(() -> rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID))
                .isInstanceOf(IllegalStateException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("광고 보너스도 남의 체중 기록이면 주지 않는다")
    void weightAdBonusRejectsOthersWeight() {
        Weight w = weightOf(OTHER_USER_ID, 0);
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));

        assertThatThrownBy(() -> rewardService.grantWeightAdBonus(SOCIAL_ID, WEIGHT_ID))
                .isInstanceOf(EntityNotFoundException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("본인 리뷰가 아니면 리뷰 보상을 주지 않는다")
    void reviewRewardRejectsOthersReview() {
        when(reviewRepository.findByIdAndUserId(REVIEW_ID, USER_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> rewardService.grantReviewReward(SOCIAL_ID, REVIEW_ID))
                .isInstanceOf(EntityNotFoundException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("지운 리뷰면 리뷰 보상을 주지 않는다")
    void reviewRewardRejectsDeletedReview() {
        Review review = mock(Review.class);
        when(review.getDelYn()).thenReturn('Y');
        when(reviewRepository.findByIdAndUserId(REVIEW_ID, USER_ID)).thenReturn(Optional.of(review));

        assertThatThrownBy(() -> rewardService.grantReviewReward(SOCIAL_ID, REVIEW_ID))
                .isInstanceOf(EntityNotFoundException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("본인의 오늘 체중 기록이면 보상한다")
    void weightRewardGrantsOwnTodayWeight() {
        Weight w = weightOf(USER_ID, 0);
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));
        when(pieceRepository.findByUser(user)).thenReturn(Optional.of(new Piece(user)));
        when(userRewardDailyRepository.save(any(UserRewardDaily.class))).thenAnswer(inv -> inv.getArgument(0));

        rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID);

        verify(rewardHistoryRepository, atLeastOnce()).save(any(RewardHistory.class));
    }

    @Test
    @DisplayName("자정 직후 보상을 위해 어제 본인 기록은 허용한다")
    void weightAdBonusAllowsYesterdayWeight() {
        Weight w = weightOf(USER_ID, 1);
        when(w.getRegDateTime()).thenReturn(DateTimeUtils.now().minusDays(1));
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));
        when(pieceRepository.findByUser(user)).thenReturn(Optional.of(new Piece(user)));
        when(userRewardDailyRepository.save(any(UserRewardDaily.class))).thenAnswer(inv -> inv.getArgument(0));

        rewardService.grantWeightAdBonus(SOCIAL_ID, WEIGHT_ID);

        verify(rewardHistoryRepository, atLeastOnce()).save(any(RewardHistory.class));
    }

    @Test
    @DisplayName("기록 보상(옛 경로)은 어제 기록이면 주지 않는다 — 어제 보충분은 그램 없음 (M-050)")
    void weightRewardRejectsYesterdayWeight() {
        Weight w = weightOf(USER_ID, 1);
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));

        assertThatThrownBy(() -> rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID))
                .isInstanceOf(IllegalStateException.class);
        verify(pieceRepository, never()).findByUser(any());
    }

    @Test
    @DisplayName("오늘 보충한 어제 기록으로는 광고 보너스를 주지 않는다 (M-050)")
    void weightAdBonusRejectsBackfilledYesterdayWeight() {
        Weight w = weightOf(USER_ID, 1);
        when(w.getRegDateTime()).thenReturn(DateTimeUtils.now());
        when(weightRepository.findById(WEIGHT_ID)).thenReturn(Optional.of(w));

        assertThatThrownBy(() -> rewardService.grantWeightAdBonus(SOCIAL_ID, WEIGHT_ID))
                .isInstanceOf(IllegalStateException.class);
        verify(pieceRepository, never()).findByUser(any());
    }
}
