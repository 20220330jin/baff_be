package com.sa.baff.api;

import com.sa.baff.model.dto.WeightDto;
import com.sa.baff.model.vo.WeightVO;
import com.sa.baff.service.WeightService;
import lombok.RequiredArgsConstructor;
import com.sa.baff.model.dto.RewardDto;
import com.sa.baff.service.DailyRewardLimitException;
import com.sa.baff.service.RewardService;
import org.springframework.dao.DataIntegrityViolationException;
import com.sa.baff.util.DateTimeUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 체중 관리 관련 API 모음
 */
@Slf4j
@RestController
@RequestMapping("/api/weight")
@RequiredArgsConstructor
public class WeightRestController {
    private final WeightService weightService;
    private final RewardService rewardService;

    /**
     * 체중 기록 + 그램 지급 (M-050)
     * - 저장과 지급은 트랜잭션이 따로다: 지급이 실패해도 기록은 남고 rewardStatus 로 알린다
     * - withReward=true(토스)일 때만 지급을 함께 처리한다 — 웹은 기존처럼 저장만
     * - 오늘 날짜 기록만 지급한다 (어제 보충은 NONE)
     */
    @PostMapping("/recordWeight")
    public WeightDto.recordWeightResponse recordWeight(@RequestBody WeightVO.recordWeight recordWeightParam, @AuthenticationPrincipal String socialId) {
        Long weightId = weightService.recordWeight(recordWeightParam, socialId);
        WeightDto.recordWeightResponse response = new WeightDto.recordWeightResponse(weightId);

        if (!Boolean.TRUE.equals(recordWeightParam.getWithReward())) {
            return response;
        }
        boolean isToday = recordWeightParam.getRecordDate().toLocalDate().equals(DateTimeUtils.now().toLocalDate());
        if (!isToday) {
            response.setRewardStatus("NONE");
            return response;
        }
        try {
            RewardDto.rewardResponse reward = rewardService.grantWeightReward(socialId, weightId);
            response.setRewardStatus("GRANTED");
            response.setEarnedGrams(reward.getEarnedGrams());
            response.setRewardMessage(reward.getMessage());
        } catch (DailyRewardLimitException | DataIntegrityViolationException alreadyReceived) {
            // 하루 한도 · 동시 지급으로 유니크 제약에 걸림 — 둘 다 오늘 이미 받은 것
            response.setRewardStatus("ALREADY");
        } catch (RuntimeException e) {
            log.error("체중 기록 그램 지급 실패: weightId={}", weightId, e);
            response.setRewardStatus("FAILED");
        }
        return response;
    }

    @GetMapping("/getWeightList")
    public WeightDto.getWeightList getWeightList(@AuthenticationPrincipal String socialId) {
        return weightService.getWeightList(socialId);
    }

    /**
     * 현재 체중 조회 API
     * - 목표 설정 페이지에서 이용
     */
    @GetMapping("/getCurrentWeight")
    public WeightDto.getCurrentWeight getCurrentWeight(@AuthenticationPrincipal String socialId) {
        return weightService.getCurrentWeight(socialId);
    }

    /**
     * 유저의 특정 기간 체중 기록 조회 API
     * - 배틀 진행 중 탭에서 유저의 체중 변화를 알기 위함
     */
    @GetMapping("/getBattleWeightHistory")
    public List<WeightDto.getBattleWeightHistory> getBattleWeightHistory(@ModelAttribute WeightVO.getBattleWeightHistoryParam getBattleWeightHistoryParam) {
        return weightService.getBattleWeightHistory(getBattleWeightHistoryParam);
    }

    @GetMapping("/getWeightDataForDashboard")
    public WeightDto.getWeightDataForDashboard getWeightDataForDashboard() {
        return weightService.getWeightDataForDashboard();
    }

}

