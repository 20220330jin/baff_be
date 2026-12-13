package com.sa.baff.service;

/**
 * M-050 — 오늘 그 보상의 하루 한도를 이미 다 썼다.
 * IllegalStateException 을 이어 받아 기존 409 응답은 그대로 두고, 체중 기록 응답에서만 ALREADY 로 가려낸다.
 */
public class DailyRewardLimitException extends IllegalStateException {
    public DailyRewardLimitException(String message) {
        super(message);
    }
}
