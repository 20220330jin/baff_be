package com.sa.baff.api;

import com.sa.baff.model.dto.RewardDto;
import com.sa.baff.model.dto.WeightDto;
import com.sa.baff.model.vo.WeightVO;
import com.sa.baff.service.DailyRewardLimitException;
import com.sa.baff.service.RewardService;
import org.springframework.dao.DataIntegrityViolationException;
import com.sa.baff.service.WeightService;
import com.sa.baff.util.DateTimeUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** M-050 — 오늘 기록은 저장과 그램 지급을 한 번에, 결과를 rewardStatus 로 알린다 */
@ExtendWith(MockitoExtension.class)
class WeightRestControllerRecordTest {

    @Mock private WeightService weightService;
    @Mock private RewardService rewardService;

    @InjectMocks private WeightRestController controller;

    private static final String SOCIAL_ID = "toss_42";
    private static final Long WEIGHT_ID = 5L;

    private WeightVO.recordWeight param(int daysAgo) {
        WeightVO.recordWeight p = new WeightVO.recordWeight();
        p.setWeight(70.0);
        p.setRecordDate(DateTimeUtils.now().toLocalDate().minusDays(daysAgo).atStartOfDay());
        p.setWithReward(true);
        return p;
    }

    @Test
    @DisplayName("오늘 기록이면 지급하고 GRANTED 와 그램을 싣는다")
    void todayGrants() {
        WeightVO.recordWeight p = param(0);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);
        when(rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID))
                .thenReturn(RewardDto.rewardResponse.builder().earnedGrams(3).message("3g 적립").build());

        WeightDto.recordWeightResponse res = controller.recordWeight(p, SOCIAL_ID);

        assertThat(res.getId()).isEqualTo(WEIGHT_ID);
        assertThat(res.getRewardStatus()).isEqualTo("GRANTED");
        assertThat(res.getEarnedGrams()).isEqualTo(3);
        assertThat(res.getRewardMessage()).isEqualTo("3g 적립");
    }

    @Test
    @DisplayName("오늘 이미 받았으면 ALREADY")
    void alreadyReceived() {
        WeightVO.recordWeight p = param(0);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);
        when(rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID)).thenThrow(new DailyRewardLimitException("오늘은 이미"));

        WeightDto.recordWeightResponse res = controller.recordWeight(p, SOCIAL_ID);

        assertThat(res.getId()).isEqualTo(WEIGHT_ID);
        assertThat(res.getRewardStatus()).isEqualTo("ALREADY");
        assertThat(res.getEarnedGrams()).isNull();
    }

    @Test
    @DisplayName("지급 중 오류면 기록 번호는 주고 FAILED")
    void rewardFailureKeepsRecord() {
        WeightVO.recordWeight p = param(0);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);
        when(rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID)).thenThrow(new RuntimeException("promo down"));

        WeightDto.recordWeightResponse res = controller.recordWeight(p, SOCIAL_ID);

        assertThat(res.getId()).isEqualTo(WEIGHT_ID);
        assertThat(res.getRewardStatus()).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("어제 보충이면 지급하지 않고 NONE")
    void yesterdayBackfillNoReward() {
        WeightVO.recordWeight p = param(1);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);

        WeightDto.recordWeightResponse res = controller.recordWeight(p, SOCIAL_ID);

        assertThat(res.getRewardStatus()).isEqualTo("NONE");
        verify(rewardService, never()).grantWeightReward(any(), anyLong());
    }

    @Test
    @DisplayName("withReward 를 안 보내면(웹) 저장만 하고 지급하지 않는다")
    void webRecordDoesNotGrant() {
        WeightVO.recordWeight p = param(0);
        p.setWithReward(null);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);

        WeightDto.recordWeightResponse res = controller.recordWeight(p, SOCIAL_ID);

        assertThat(res.getId()).isEqualTo(WEIGHT_ID);
        assertThat(res.getRewardStatus()).isNull();
        verify(rewardService, never()).grantWeightReward(any(), anyLong());
    }

    @Test
    @DisplayName("동시 지급으로 하루 한도 유니크 제약에 걸리면 ALREADY")
    void concurrentGrantIsAlready() {
        WeightVO.recordWeight p = param(0);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);
        when(rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID)).thenThrow(new DataIntegrityViolationException("uk"));

        assertThat(controller.recordWeight(p, SOCIAL_ID).getRewardStatus()).isEqualTo("ALREADY");
    }

    @Test
    @DisplayName("하루 한도가 아닌 상태 오류는 ALREADY 로 숨기지 않고 FAILED")
    void otherStateErrorIsFailed() {
        WeightVO.recordWeight p = param(0);
        when(weightService.recordWeight(p, SOCIAL_ID)).thenReturn(WEIGHT_ID);
        when(rewardService.grantWeightReward(SOCIAL_ID, WEIGHT_ID)).thenThrow(new IllegalStateException("최근 기록만"));

        assertThat(controller.recordWeight(p, SOCIAL_ID).getRewardStatus()).isEqualTo("FAILED");
    }
}
