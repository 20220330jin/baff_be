package com.sa.baff.model.vo;

import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 체중 관리 VO 모음
 */
public class WeightVO {

    @Getter
    @Setter
    public static class recordWeight {
        private Double weight;
        private LocalDateTime recordDate;
        /** M-050 — true 면 저장과 함께 그램 지급(토스). 웹은 보내지 않아 기존 동작 그대로 */
        private Boolean withReward;
    }

    @Getter
    @Setter
    public static class getBattleWeightHistoryParam {
        private Long userId;
        private LocalDate startDate;
        private LocalDate endDate;
    }

}
