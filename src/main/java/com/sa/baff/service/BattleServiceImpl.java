package com.sa.baff.service;

import com.sa.baff.domain.*;
import com.sa.baff.model.dto.BattleRoomDto;
import com.sa.baff.model.vo.BattleRoomVO;
import com.sa.baff.repository.*;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import com.sa.baff.util.BattleStatus;
import com.sa.baff.util.DateTimeUtils;
import com.sa.baff.util.GoalType;
import com.sa.baff.util.InviteStatus;
import jakarta.persistence.EntityNotFoundException;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional

public class BattleServiceImpl implements BattleService {

    private final BattleRoomRepository battleRoomRepository;
    private final BattleParticipantRepository battleParticipantRepository;
    private final UserRepository userRepository;
    private final AccountLinkedUserResolver accountLinkedUserResolver;
    private final WeightRepository weightRepository;
    private final BattleInviteRepository battleInviteRepository;
    private final PieceService pieceService;

    @Override
    public void createBattleRoom(BattleRoomVO.createBattleRoom createBattleRoomParam) {
        UserB host = accountLinkedUserResolver.resolveActiveUserBySocialId(createBattleRoomParam.getSocialId()).orElseThrow(() -> new EntityNotFoundException("User not found"));

        String entryCode = UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        BattleRoom battleRoom = BattleRoom.builder()
                .name(createBattleRoomParam.getName())
                .password(createBattleRoomParam.getPassword())
                .description(createBattleRoomParam.getDescription())
                .maxParticipants(createBattleRoomParam.getMaxParticipants())
                .host(host)
                .status(BattleStatus.WAITING)
                .durationDays(createBattleRoomParam.getDurationDays())
                .entryCode(entryCode)
                .build();

        BattleRoom saveRoom = battleRoomRepository.save(battleRoom);

        BattleParticipant participant = BattleParticipant.builder()
                .user(host)
                .room(saveRoom)
                .build();
        battleParticipantRepository.save(participant);
    }

    @Override
    public List<BattleRoomDto.getBattleRoomList> getBattleRoomList(String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId).orElseThrow(() -> new EntityNotFoundException("User not found"));
        /**
         * 배틀 목록을 조회하기 전, 만료된 배틀의 상태를 업데이트
         */
        checkAndEndBattles(user);

        // delYn이 'N'이고 방도 삭제되지 않은 유효한 참가자 목록만 가져옵니다.
        List<BattleParticipant> participants = battleParticipantRepository.findAllByUserAndDelYnAndRoomDelYn(user, 'N', 'N');

        Collections.reverse(participants);

        List<BattleRoomDto.getBattleRoomList> battleRoomList = participants.stream()
                .filter(participant -> participant.getRoom().getStatus() == BattleStatus.WAITING)
                .map(participant -> {
                    BattleRoom battleRoom = participant.getRoom();

                    long currentParticipants = battleParticipantRepository.findAllByRoomAndDelYn(battleRoom, 'N').size();


                    BattleRoomDto.getBattleRoomList getBattleRoomList = new BattleRoomDto.getBattleRoomList();

                    getBattleRoomList.setName(battleRoom.getName());
                    getBattleRoomList.setPassword(battleRoom.getPassword());
                    getBattleRoomList.setDescription(battleRoom.getDescription());
                    getBattleRoomList.setHostId(battleRoom.getHost().getId());
                    getBattleRoomList.setHostNickName(battleRoom.getHost().getNickname());
                    getBattleRoomList.setStatus(battleRoom.getStatus());
                    getBattleRoomList.setMaxParticipant(battleRoom.getMaxParticipants());
                    getBattleRoomList.setCurrentParticipant((int) currentParticipants);
                    getBattleRoomList.setDurationDays(battleRoom.getDurationDays());
                    getBattleRoomList.setStartDate(battleRoom.getStartDate());
                    getBattleRoomList.setEndDate(battleRoom.getEndDate());
                    getBattleRoomList.setEntryCode(battleRoom.getEntryCode());

                    return getBattleRoomList;
                }).collect(Collectors.toList());

        return battleRoomList;
    }

    @Override
    public void joinBattleRoom(String entryCode, String password, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        // 1. entryCode로 방 찾기
        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        // 2. 방 상태 확인
        if (battleRoom.getStatus() != BattleStatus.WAITING) {
            throw new IllegalStateException("대결이 이미 시작되었거나 종료되었습니다.");
        }

        // 3. 비밀번호 확인
        if (battleRoom.getPassword() != null && !battleRoom.getPassword().equals(password)) {
            throw new IllegalArgumentException("비밀번호가 올바르지 않습니다.");
        }

        // 4. 최대 인원수 확인
        long activeParticipantsCount = battleParticipantRepository.findAllByRoomAndDelYn(battleRoom, 'N').size();
        if (activeParticipantsCount >= battleRoom.getMaxParticipants()) {
            throw new IllegalStateException("방의 최대 인원이 초과되었습니다.");
        }

        // 5. 중복 참여 방지 (활성 참가자만 체크)
        Optional<BattleParticipant> existingParticipant = battleParticipantRepository.findByRoomAndUserAndDelYn(battleRoom, user, 'N');
        if (existingParticipant.isPresent()) {
            throw new IllegalStateException("이미 참가한 방입니다.");
        }

        // 6. BattleParticipant 엔티티 생성 및 저장
        BattleParticipant participant = BattleParticipant.builder()
                .user(user)
                .room(battleRoom)
                .build();
        battleParticipantRepository.save(participant);
    }

    @Override
    public BattleRoomDto.getBattleRoomDetails.battleRoomDetail getBattleRoomDetails(String entryCode) {
        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        // Repository에서 delYn이 'N'인 활성 참가자만 조회
        List<BattleParticipant> participants = battleParticipantRepository.findAllByRoomAndDelYn(battleRoom, 'N');

        List<BattleRoomDto.getBattleRoomDetails.ParticipantInfo> participantInfoList = participants.stream()
                .map(participant -> {
                    BattleRoomDto.getBattleRoomDetails.ParticipantInfo info = new BattleRoomDto.getBattleRoomDetails.ParticipantInfo();
                    info.setUserNickname(participant.getUser().getNickname());
                    info.setUserId(participant.getUser().getId());
                    info.setStartingWeight(participant.getStartingWeight());

                    // 시작된 대결은 정산과 같은 기준(endDate까지 마지막 기록), 시작 전은 최신 기록
                    Optional<Weight> latestWeight = battleRoom.getEndDate() != null
                            ? weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(participant.getUser(), battleRoom.getEndDate().atTime(LocalTime.MAX))
                            : weightRepository.findFirstByUserOrderByRecordDateDesc(participant.getUser());
                    Double currentWeight = latestWeight
                            .map(Weight::getWeight)
                            .orElse(participant.getStartingWeight());
                    info.setCurrentWeight(currentWeight);

                    double progress = calculateProgress(participant, currentWeight);
                    info.setProgress(progress);

                    info.setGoalType(participant.getGoalType());
                    info.setTargetValue(participant.getTargetValue());
                    info.setReady(participant.isReady());

                    return info;
                })
                .sorted(Comparator.comparingDouble(BattleRoomDto.getBattleRoomDetails.ParticipantInfo::getProgress).reversed())
                .collect(Collectors.toList());

        for (int i = 0; i < participantInfoList.size(); i++) {
            participantInfoList.get(i).setRank(i + 1);
        }

        BattleRoomDto.getBattleRoomDetails.battleRoomDetail response = new BattleRoomDto.getBattleRoomDetails.battleRoomDetail();
        response.setName(battleRoom.getName());
        response.setDescription(battleRoom.getDescription());
        response.setStatus(battleRoom.getStatus());
        response.setMaxParticipants(battleRoom.getMaxParticipants());
        response.setCurrentParticipants(participants.size());
        response.setDurationDays(battleRoom.getDurationDays());
        response.setStartDate(battleRoom.getStartDate());
        response.setEndDate(battleRoom.getEndDate());
        response.setEntryCode(battleRoom.getEntryCode());
        response.setParticipants(participantInfoList);
        response.setHostId(battleRoom.getHost().getId());
        response.setBetAmount(battleRoom.getBetAmount());

        return response;
    }

    @Override
    public void battleGoalSetting(String entryCode, BattleRoomVO.battleGoalSetting battleGoalSetting, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        // 1. entryCode로 방 찾기
        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        // 2. 해당 방의 참가자(BattleParticipant)를 찾아옴
        BattleParticipant participant = battleParticipantRepository.findByRoomAndUserAndDelYn(battleRoom, user, 'N')
                .orElseThrow(() -> new IllegalArgumentException("참가자를 찾을 수 없습니다."));

        // 3. 목표 정보와 시작 체중 업데이트
        participant.setGoalType(battleGoalSetting.getGoalType());
        participant.setTargetValue(battleGoalSetting.getTargetValue());

        // 시작 체중 (startingWeight) 설정 - 목표 설정하는날 기준 가장 최신의 체중 기록 기준
        Double startingWeight = weightRepository.findFirstByUserOrderByRecordDateDesc(user)
                .map(Weight::getWeight)
                .orElseThrow(() -> new IllegalArgumentException("시작 체중 기록이 없습니다."));

        participant.setStartingWeight(startingWeight);

        // 4. 준비 상태(isReady)를 true로 변경
        participant.setReady(true);
    }

    @Override
    public void battleStart(String entryCode, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        // M-049: 방장만 · 대기 방만 — 재호출로 내기 조각이 또 빠지지 않게
        if (!battleRoom.getHost().getId().equals(user.getId())) {
            throw new IllegalArgumentException("호스트만 대결을 시작할 수 있습니다.");
        }
        if (battleRoom.getStatus() != BattleStatus.WAITING) {
            throw new IllegalStateException("대기 중인 방만 시작할 수 있습니다.");
        }

        // 내기가 설정된 경우, 모든 참가자의 조각을 차감
        if (battleRoom.getBetAmount() != null && battleRoom.getBetAmount() > 0) {
            List<BattleParticipant> participants = battleParticipantRepository.findAllByRoomAndDelYn(battleRoom, 'N');
            for (BattleParticipant participant : participants) {
                pieceService.deductForBet(participant.getUser(), battleRoom.getBetAmount(), battleRoom);
            }
        }

        LocalDate now = DateTimeUtils.now().toLocalDate();
        LocalDate endDate = now.plusDays(battleRoom.getDurationDays());

        battleRoom.setStatus(BattleStatus.IN_PROGRESS);
        battleRoom.setStartDate(now);
        battleRoom.setEndDate(endDate);
    }

    /**
     * 진행 중인 배틀 목록을 조회하고, 필요한 모든 데이터를 계산하여 반환
     */
    @Override
    public BattleRoomDto.ActiveBattleData activeBattles(String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        /**
         * 배틀 목록을 조회하기 전, 만료된 배틀의 상태를 업데이트
         */
        checkAndEndBattles(user);

        // delYn이 'N'인 유효한 참가자만 가져옵니다.
        List<BattleParticipant> participants = battleParticipantRepository.findAllByUserAndDelYnAndRoomDelYn(user, 'N', 'N');

        Collections.reverse(participants);

        List<BattleRoomDto.BattleSummaryData> battleSummaryData = participants.stream()
                .filter(p -> p.getRoom().getStatus() == BattleStatus.IN_PROGRESS)
                .map(participant -> {
                    BattleRoom battleRoom = participant.getRoom();

                    // 상대 참가자도 delYn이 'N'인 경우만 찾습니다.
                    BattleParticipant opponentParticipant = battleParticipantRepository.findByRoomAndUserNotAndDelYn(battleRoom, user, 'N')
                            .orElseThrow(() -> new IllegalArgumentException("상대방이 없습니다."));

                    // 현재 사용자와 상대방의 최신 체중을 조회 (LocalDate를 LocalDateTime으로 변환하기 위해 atStartOfDay 사용)
                    Double myCurrentWeight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(user, battleRoom.getEndDate().atTime(LocalTime.MAX))
                            .map(Weight::getWeight)
                            .orElse(participant.getStartingWeight());

                    Double opponentCurrentWeight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(opponentParticipant.getUser(), battleRoom.getEndDate().atTime(LocalTime.MAX))
                            .map(Weight::getWeight)
                            .orElse(opponentParticipant.getStartingWeight());

                    double myProgress = 0.0;
                    double myWeightChange = 0.0;
                    GoalType myGoalType = participant.getGoalType();

                    if (myGoalType == GoalType.WEIGHT_LOSS || myGoalType == GoalType.PERCENTAGE_LOSS) {
                        myWeightChange = participant.getStartingWeight() - myCurrentWeight;
                        Double myTargetWeightLoss = calculateTargetWeightLoss(participant);
                        if (myTargetWeightLoss != null && myTargetWeightLoss > 0) {
                            myProgress = (myWeightChange / myTargetWeightLoss) * 100;
                        }
                    } else if (myGoalType == GoalType.WEIGHT_GAIN) {
                        myWeightChange = myCurrentWeight - participant.getStartingWeight();
                        if (participant.getTargetValue() != null && participant.getTargetValue() > 0) {
                            myProgress = (myWeightChange / participant.getTargetValue()) * 100;
                        }
                    } else if (myGoalType == GoalType.MAINTAIN) {
                        // 유지 목표는 시작 체중과의 차이가 적을수록 높은 점수를 받습니다.
                        // 음수 값으로 계산하여 0에 가까울수록 좋은 결과가 되도록 합니다.
                        myWeightChange = myCurrentWeight - participant.getStartingWeight();
                        myProgress = -Math.abs(myWeightChange);
                    }

                    double opponentProgress = 0.0;
                    double opponentWeightChange = 0.0;
                    GoalType opponentGoalType = opponentParticipant.getGoalType();

                    if (opponentGoalType == GoalType.WEIGHT_LOSS || opponentGoalType == GoalType.PERCENTAGE_LOSS) {
                        opponentWeightChange = opponentParticipant.getStartingWeight() - opponentCurrentWeight;
                        Double opponentTargetWeightLoss = calculateTargetWeightLoss(opponentParticipant);
                        if (opponentTargetWeightLoss != null && opponentTargetWeightLoss > 0) {
                            opponentProgress = (opponentWeightChange / opponentTargetWeightLoss) * 100;
                        }
                    } else if (opponentGoalType == GoalType.WEIGHT_GAIN) {
                        opponentWeightChange = opponentCurrentWeight - opponentParticipant.getStartingWeight();
                        if (opponentParticipant.getTargetValue() != null && opponentParticipant.getTargetValue() > 0) {
                            opponentProgress = (opponentWeightChange / opponentParticipant.getTargetValue()) * 100;
                        }
                    } else if (opponentGoalType == GoalType.MAINTAIN) {
                        opponentWeightChange = opponentCurrentWeight - opponentParticipant.getStartingWeight();
                        opponentProgress = -Math.abs(opponentWeightChange);
                    }
                    // 기간을 계산합니다.
                    LocalDate now = LocalDate.now();
                    long totalDays = ChronoUnit.DAYS.between(battleRoom.getStartDate(), battleRoom.getEndDate());
                    long daysRemaining = ChronoUnit.DAYS.between(now, battleRoom.getEndDate());

                    // 승자를 결정 (진행률 기준으로)
                    String winner = "tie";
                    if (Math.round(myProgress) > Math.round(opponentProgress)) {
                        winner = "me";
                    } else if (Math.round(opponentProgress) > Math.round(myProgress)) {
                        winner = "opponent";
                    }

                    Double myTargetWeightLoss = null;
                    if (myGoalType == GoalType.WEIGHT_LOSS || myGoalType == GoalType.PERCENTAGE_LOSS) {
                        myTargetWeightLoss = calculateTargetWeightLoss(participant);
                    } else if (myGoalType == GoalType.WEIGHT_GAIN) {
                        myTargetWeightLoss = participant.getTargetValue();
                    } else if (myGoalType == GoalType.MAINTAIN) {
                        myTargetWeightLoss = 0.0;
                    }

                    Double opponentTargetWeightLoss = null;
                    if (opponentGoalType == GoalType.WEIGHT_LOSS || opponentGoalType == GoalType.PERCENTAGE_LOSS) {
                        opponentTargetWeightLoss = calculateTargetWeightLoss(opponentParticipant);
                    } else if (opponentGoalType == GoalType.WEIGHT_GAIN) {
                        opponentTargetWeightLoss = opponentParticipant.getTargetValue();
                    } else if (opponentGoalType == GoalType.MAINTAIN) {
                        opponentTargetWeightLoss = 0.0;
                    }

                    return BattleRoomDto.BattleSummaryData.builder()
                            .entryCode(battleRoom.getEntryCode())
                            .opponentNickname(opponentParticipant.getUser().getNickname())
                            .opponentUserId(opponentParticipant.getUser().getId())
                            .myStartWeight(participant.getStartingWeight())
                            .opponentStartWeight(opponentParticipant.getStartingWeight())
                            .myCurrentWeight(myCurrentWeight)
                            .opponentCurrentWeight(opponentCurrentWeight)
                            .myTargetWeightLoss(myTargetWeightLoss)
                            .opponentTargetWeightLoss(opponentTargetWeightLoss)
                            .startDate(battleRoom.getStartDate())
                            .endDate(battleRoom.getEndDate())
                            .status(battleRoom.getStatus().toString())
                            .myWeightLoss(myWeightChange)
                            .opponentWeightLoss(opponentWeightChange)
                            .myProgress(myProgress)
                            .opponentProgress(opponentProgress)
                            .totalDays((int) totalDays)
                            .daysRemaining((int) daysRemaining)
                            .winner(winner)
                            .roomName(battleRoom.getName())
                            .myGoalType(participant.getGoalType())
                            .opponentGoalType(opponentParticipant.getGoalType())
                            .build();
                })
                .collect(Collectors.toList());

        return BattleRoomDto.ActiveBattleData.builder()
                .activeBattles(battleSummaryData)
                .build();
    }

    public BattleRoomDto.ActiveBattleData getEndedBattles(String socialId) {
        UserB user1 = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        /**
         * 배틀 목록을 조회하기 전, 만료된 배틀의 상태를 업데이트
         */
        checkAndEndBattles(user1);

        // 1. delYn이 'N'인 유효한 참가자만 가져옵니다.
        List<BattleParticipant> myParticipants = battleParticipantRepository.findAllByUserAndDelYnAndRoomDelYn(user1, 'N', 'N');

        List<BattleRoomDto.BattleSummaryData> battleSummaryData = myParticipants.stream()
                .filter(p -> p.getRoom().getStatus() == BattleStatus.ENDED)
                .map(participant -> {
                    BattleRoom battleRoom = participant.getRoom();
                    UserB user = participant.getUser();

                    // 2. 상대방 정보 조회
                    BattleParticipant opponentParticipant = battleParticipantRepository.findByRoomAndUserNotAndDelYn(battleRoom, user, 'N')
                            .orElseThrow(() -> new IllegalArgumentException("상대방이 없습니다."));

                    // 3. 최종 체중 정보 조회
                    // 배틀의 종료일(endDate)을 기준으로 최종 체중 기록을 가져옵니다.
                    Double myFinalWeight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(user, battleRoom.getEndDate().atTime(LocalTime.MAX))
                            .map(Weight::getWeight)
                            .orElse(participant.getStartingWeight());

                    Double opponentFinalWeight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(opponentParticipant.getUser(), battleRoom.getEndDate().atTime(LocalTime.MAX))
                            .map(Weight::getWeight)
                            .orElse(opponentParticipant.getStartingWeight());

                    // 목표 감량량을 계산합니다.
                    Double myTargetWeightLoss = calculateTargetWeightLoss(participant);
                    Double opponentTargetWeightLoss = calculateTargetWeightLoss(opponentParticipant);

                    // 최종 감량량 및 달성률 계산
                    Double myWeightLoss = myFinalWeight != null ? participant.getStartingWeight() - myFinalWeight : 0.0;
                    Double opponentWeightLoss = opponentFinalWeight != null ? opponentParticipant.getStartingWeight() - opponentFinalWeight : 0.0;

                    Double myProgress = (myTargetWeightLoss != null && myTargetWeightLoss > 0) ? (myWeightLoss / myTargetWeightLoss) * 100 : 0.0;
                    Double opponentProgress = (opponentTargetWeightLoss != null && opponentTargetWeightLoss > 0) ? (opponentWeightLoss / opponentTargetWeightLoss) * 100 : 0.0;

                    // 기간을 계산합니다.
                    long totalDays = ChronoUnit.DAYS.between(battleRoom.getStartDate(), battleRoom.getEndDate());

                    // 승자를 결정 (진행률 기준으로)
                    String winner = "tie";
                    if (myProgress > opponentProgress) {
                        winner = "me";
                    } else if (opponentProgress > myProgress) {
                        winner = "opponent";
                    }

                    return BattleRoomDto.BattleSummaryData.builder()
                            .entryCode(battleRoom.getEntryCode())
                            .opponentNickname(opponentParticipant.getUser().getNickname())
                            .opponentUserId(opponentParticipant.getUser().getId())
                            .myStartWeight(participant.getStartingWeight())
                            .opponentStartWeight(opponentParticipant.getStartingWeight())
                            // 종료된 배틀이므로 최종 체중을 현재 체중 필드에 매핑합니다.
                            .myCurrentWeight(myFinalWeight)
                            .opponentCurrentWeight(opponentFinalWeight)
                            .myTargetWeightLoss(myTargetWeightLoss)
                            .opponentTargetWeightLoss(opponentTargetWeightLoss)
                            .startDate(battleRoom.getStartDate())
                            .endDate(battleRoom.getEndDate())
                            .status(battleRoom.getStatus().toString())
                            .myWeightLoss(myWeightLoss)
                            .opponentWeightLoss(opponentWeightLoss)
                            .myProgress(myProgress)
                            .opponentProgress(opponentProgress)
                            .totalDays((int) totalDays)
                            .daysRemaining(0) // 종료된 배틀이므로 남은 기간은 0
                            .winner(winner)
                            .build();
                })
                .collect(Collectors.toList());

        return BattleRoomDto.ActiveBattleData.builder()
                .activeBattles(battleSummaryData)
                .build();
    }

    @Override
    public void deleteRoom(String entryCode, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId).orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        battleRoomRepository.deleteRoom(user.getId(), entryCode);

    }

    @Override
    public void leaveRoomByParticipant(String entryCode, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId).orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        battleParticipantRepository.leaveRoomByParticipant(user.getId(), entryCode);
    }

    @Override
    public List<BattleRoomDto.getParticipantsList> getParticipantsList(String entryCode) {

       return battleParticipantRepository.getParticipantsList(entryCode);
    }

    @Override
    public BattleRoomDto.getBattleDetailForReview getBattleDetailForReview(String entryCode, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        BattleParticipant myParticipant = battleParticipantRepository.findByRoomAndUserAndDelYn(battleRoom, user, 'N')
                .orElseThrow(() -> new IllegalArgumentException("사용자가 해당 배틀에 참여하고 있지 않습니다."));

        // 3. 최종 체중 기록 조회 (배틀 종료일 포함)
        LocalDate battleEndDate = battleRoom.getEndDate();

        // 배틀 종료일의 자정(LocalTime.MAX)을 포함한 LocalDateTime을 생성하여,
        // WeightRepository의 findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc 메서드를 사용합니다.
        // 이는 종료일 당일의 기록까지 모두 포함하기 위함입니다.
        LocalDateTime endOfBattleDay = battleEndDate.atStartOfDay().with(LocalTime.MAX);

        // 나의 최종 체중: 배틀 종료일 자정까지 기록된 체중 중 가장 최신 기록을 찾습니다.
        Double myFinalWeight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(user, endOfBattleDay)
                .map(Weight::getWeight)
                .orElse(myParticipant.getStartingWeight()); // 기록이 없다면 시작 체중으로 간주

        return BattleRoomDto.getBattleDetailForReview.builder()
                .battleRoomId(battleRoom.getId()) // 배틀룸 ID
                .durationDays((long) battleRoom.getDurationDays()) // 전체 진행 기간 (Long 타입 변환)
                .startWeight(myParticipant.getStartingWeight()) // 시작 체중
                .targetWeight(myParticipant.getTargetValue()) // 목표값 (감량 kg, % 또는 증량 kg)
                .currentWeight(myFinalWeight) // 배틀 종료일 기준 최종 체중
                .build();
    }

    /**
     * 만료된 배틀의 상태를 업데이트하는 내부 로직
     */
    @Transactional
    private void checkAndEndBattles(UserB user) {
        LocalDate now = LocalDate.now();
        List<BattleParticipant> myParticipants = battleParticipantRepository.findAllByUserAndDelYnAndRoomDelYn(user, 'N', 'N');

        myParticipants.forEach(participant -> {
            BattleRoom room = participant.getRoom();
            if (room.getStatus() == BattleStatus.IN_PROGRESS && now.isAfter(room.getEndDate())) {
                room.setStatus(BattleStatus.ENDED);
                battleRoomRepository.save(room);

                // 내기가 설정된 경우 조각 정산
                if (room.getBetAmount() != null && room.getBetAmount() > 0) {
                    settleBet(room);
                }
            }
        });
    }

    /**
     * 배틀 종료 시 내기 조각 정산
     */
    private void settleBet(BattleRoom room) {
        List<BattleParticipant> participants = battleParticipantRepository.findAllByRoomAndDelYn(room, 'N');
        if (participants.size() != 2) return;

        BattleParticipant p1 = participants.get(0);
        BattleParticipant p2 = participants.get(1);

        Double p1Weight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(p1.getUser(), room.getEndDate().atTime(LocalTime.MAX))
                .map(Weight::getWeight).orElse(p1.getStartingWeight());
        Double p2Weight = weightRepository.findTopByUserAndRecordDateLessThanEqualOrderByRecordDateDesc(p2.getUser(), room.getEndDate().atTime(LocalTime.MAX))
                .map(Weight::getWeight).orElse(p2.getStartingWeight());

        double p1Progress = calculateProgress(p1, p1Weight);
        double p2Progress = calculateProgress(p2, p2Weight);

        Long totalBet = room.getBetAmount() * 2;

        if (Math.round(p1Progress) > Math.round(p2Progress)) {
            pieceService.grantBetWin(p1.getUser(), totalBet, room);
        } else if (Math.round(p2Progress) > Math.round(p1Progress)) {
            pieceService.grantBetWin(p2.getUser(), totalBet, room);
        } else {
            // 무승부: 각자에게 환불
            pieceService.refundBet(p1.getUser(), room.getBetAmount(), room);
            pieceService.refundBet(p2.getUser(), room.getBetAmount(), room);
        }
    }

    private double calculateProgress(BattleParticipant participant, Double currentWeight) {
        GoalType goalType = participant.getGoalType();
        if (goalType == GoalType.WEIGHT_LOSS || goalType == GoalType.PERCENTAGE_LOSS) {
            double weightChange = participant.getStartingWeight() - currentWeight;
            Double target = calculateTargetWeightLoss(participant);
            return (target != null && target > 0) ? (weightChange / target) * 100 : 0.0;
        } else if (goalType == GoalType.WEIGHT_GAIN) {
            double weightChange = currentWeight - participant.getStartingWeight();
            return (participant.getTargetValue() != null && participant.getTargetValue() > 0) ? (weightChange / participant.getTargetValue()) * 100 : 0.0;
        } else if (goalType == GoalType.MAINTAIN) {
            return -Math.abs(currentWeight - participant.getStartingWeight());
        }
        return 0.0;
    }

    @Override
    public void inviteUser(String entryCode, Long inviteeUserId, String socialId) {
        UserB inviter = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        if (battleRoom.getStatus() != BattleStatus.WAITING) {
            throw new IllegalStateException("대기 중인 방에서만 초대할 수 있습니다.");
        }

        UserB invitee = userRepository.findUserIdById(inviteeUserId)
                .orElseThrow(() -> new IllegalArgumentException("초대할 사용자를 찾을 수 없습니다."));

        // 이미 초대한 경우 체크
        if (battleInviteRepository.existsByRoomAndInviteeAndStatusAndDelYn(battleRoom, invitee, InviteStatus.PENDING, 'N')) {
            throw new IllegalStateException("이미 초대한 사용자입니다.");
        }

        // 이미 참가한 경우 체크
        if (battleParticipantRepository.findByRoomAndUserAndDelYn(battleRoom, invitee, 'N').isPresent()) {
            throw new IllegalStateException("이미 참가한 사용자입니다.");
        }

        BattleInvite invite = BattleInvite.builder()
                .room(battleRoom)
                .inviter(inviter)
                .invitee(invitee)
                .build();
        battleInviteRepository.save(invite);
    }

    @Override
    public List<BattleRoomDto.InviteInfo> getMyInvites(String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        List<BattleInvite> invites = battleInviteRepository.findAllByInviteeAndStatusAndDelYn(user, InviteStatus.PENDING, 'N');

        return invites.stream()
                .map(invite -> BattleRoomDto.InviteInfo.builder()
                        .inviteId(invite.getId())
                        .roomName(invite.getRoom().getName())
                        .entryCode(invite.getRoom().getEntryCode())
                        .inviterNickname(invite.getInviter().getNickname())
                        .status(invite.getStatus())
                        .build())
                .collect(Collectors.toList());
    }

    @Override
    public void acceptInvite(Long inviteId, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleInvite invite = battleInviteRepository.findById(inviteId)
                .orElseThrow(() -> new IllegalArgumentException("초대를 찾을 수 없습니다."));

        if (!invite.getInvitee().getId().equals(user.getId())) {
            throw new IllegalArgumentException("본인의 초대만 수락할 수 있습니다.");
        }

        BattleRoom battleRoom = invite.getRoom();

        // 최대 인원 체크
        long activeCount = battleParticipantRepository.findAllByRoomAndDelYn(battleRoom, 'N').size();
        if (activeCount >= battleRoom.getMaxParticipants()) {
            throw new IllegalStateException("방의 최대 인원이 초과되었습니다.");
        }

        // 중복 참가 체크
        if (battleParticipantRepository.findByRoomAndUserAndDelYn(battleRoom, user, 'N').isPresent()) {
            throw new IllegalStateException("이미 참가한 방입니다.");
        }

        invite.setStatus(InviteStatus.ACCEPTED);

        BattleParticipant participant = BattleParticipant.builder()
                .user(user)
                .room(battleRoom)
                .build();
        battleParticipantRepository.save(participant);
    }

    @Override
    public void declineInvite(Long inviteId, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleInvite invite = battleInviteRepository.findById(inviteId)
                .orElseThrow(() -> new IllegalArgumentException("초대를 찾을 수 없습니다."));

        if (!invite.getInvitee().getId().equals(user.getId())) {
            throw new IllegalArgumentException("본인의 초대만 거절할 수 있습니다.");
        }

        invite.setStatus(InviteStatus.DECLINED);
    }

    @Override
    public void setBetAmount(String entryCode, Long betAmount, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        if (!battleRoom.getHost().getId().equals(user.getId())) {
            throw new IllegalArgumentException("호스트만 내기를 설정할 수 있습니다.");
        }

        if (battleRoom.getStatus() != BattleStatus.WAITING) {
            throw new IllegalStateException("대기 중인 방에서만 내기를 설정할 수 있습니다.");
        }

        // 모든 참가자의 잔액 확인
        List<BattleParticipant> participants = battleParticipantRepository.findAllByRoomAndDelYn(battleRoom, 'N');
        for (BattleParticipant participant : participants) {
            if (!pieceService.hasEnoughBalance(participant.getUser().getSocialId(), betAmount)) {
                throw new IllegalStateException("조각이 부족한 참가자가 있습니다.");
            }
        }

        battleRoom.setBetAmount(betAmount);
        battleRoomRepository.save(battleRoom);
    }

    @Override
    public void cancelInvite(Long inviteId, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleInvite invite = battleInviteRepository.findById(inviteId)
                .orElseThrow(() -> new IllegalArgumentException("초대를 찾을 수 없습니다."));

        if (!invite.getInviter().getId().equals(user.getId())) {
            throw new IllegalArgumentException("본인이 보낸 초대만 취소할 수 있습니다.");
        }

        if (invite.getStatus() != InviteStatus.PENDING) {
            throw new IllegalStateException("대기 중인 초대만 취소할 수 있습니다.");
        }

        invite.setStatus(InviteStatus.CANCELLED);
    }

    @Override
    public List<BattleRoomDto.SentInviteInfo> getSentInvites(String entryCode, String socialId) {
        UserB user = accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)
                .orElseThrow(() -> new IllegalArgumentException("사용자를 찾을 수 없습니다."));

        BattleRoom battleRoom = battleRoomRepository.findByEntryCode(entryCode)
                .orElseThrow(() -> new IllegalArgumentException("방을 찾을 수 없습니다."));

        List<BattleInvite> invites = battleInviteRepository.findAllByRoomAndInviterAndDelYn(battleRoom, user, 'N');

        return invites.stream()
                .map(invite -> BattleRoomDto.SentInviteInfo.builder()
                        .inviteId(invite.getId())
                        .inviteeNickname(invite.getInvitee().getNickname())
                        .inviteeUserId(invite.getInvitee().getId())
                        .status(invite.getStatus())
                        .build())
                .collect(Collectors.toList());
    }

    private Double calculateTargetWeightLoss(BattleParticipant participant) {
        if (participant.getGoalType() == GoalType.WEIGHT_LOSS) {
            return participant.getTargetValue();
        } else if (participant.getGoalType() == GoalType.PERCENTAGE_LOSS) {
            if (participant.getStartingWeight() != null && participant.getTargetValue() != null) {
                return participant.getStartingWeight() * (participant.getTargetValue() / 100.0);
            }
        }
        return 0.0;
    }
}
