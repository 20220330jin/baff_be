package com.sa.baff.service;

import com.sa.baff.domain.BattleParticipant;
import com.sa.baff.domain.BattleRoom;
import com.sa.baff.domain.UserB;
import com.sa.baff.repository.BattleParticipantRepository;
import com.sa.baff.repository.BattleRoomRepository;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import com.sa.baff.util.BattleStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

/** M-049 — 대결 시작은 방장만 · 대기 방만 (재호출로 내기 그램을 또 빼지 않는다) */
@ExtendWith(MockitoExtension.class)
class BattleServiceImplStartTest {

    @Mock private BattleRoomRepository battleRoomRepository;
    @Mock private BattleParticipantRepository battleParticipantRepository;
    @Mock private AccountLinkedUserResolver accountLinkedUserResolver;
    @Mock private PieceService pieceService;

    @InjectMocks private BattleServiceImpl service;

    private static final String ENTRY_CODE = "ABC123";
    private static final Long BET = 10L;

    @Test
    @DisplayName("방장이 대기 방을 시작하면 참가자 내기를 한 번 빼고 진행 중으로 바꾼다")
    void hostStartsWaitingRoom() throws Exception {
        UserB host = user(1L);
        UserB guest = user(2L);
        BattleRoom room = room(host, BattleStatus.WAITING);
        login("s1", host);
        when(battleRoomRepository.findByEntryCode(ENTRY_CODE)).thenReturn(Optional.of(room));
        when(battleParticipantRepository.findAllByRoomAndDelYn(room, 'N'))
                .thenReturn(List.of(participant(host, room), participant(guest, room)));

        service.battleStart(ENTRY_CODE, "s1");

        verify(pieceService, times(2)).deductForBet(any(), anyLong(), any());
        assertThat(room.getStatus()).isEqualTo(BattleStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("방장이 아니면 시작하지 못하고 그램도 빠지지 않는다")
    void nonHostCannotStart() throws Exception {
        UserB host = user(1L);
        UserB guest = user(2L);
        BattleRoom room = room(host, BattleStatus.WAITING);
        login("s2", guest);
        when(battleRoomRepository.findByEntryCode(ENTRY_CODE)).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> service.battleStart(ENTRY_CODE, "s2"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(pieceService, never()).deductForBet(any(), anyLong(), any());
        assertThat(room.getStatus()).isEqualTo(BattleStatus.WAITING);
    }

    @Test
    @DisplayName("이미 진행 중인 방을 다시 시작하면 거부하고 그램을 또 빼지 않는다")
    void restartIsRejected() throws Exception {
        UserB host = user(1L);
        BattleRoom room = room(host, BattleStatus.IN_PROGRESS);
        login("s1", host);
        when(battleRoomRepository.findByEntryCode(ENTRY_CODE)).thenReturn(Optional.of(room));

        assertThatThrownBy(() -> service.battleStart(ENTRY_CODE, "s1"))
                .isInstanceOf(IllegalStateException.class);
        verify(pieceService, never()).deductForBet(any(), anyLong(), any());
    }

    private void login(String socialId, UserB user) {
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(socialId)).thenReturn(Optional.of(user));
    }

    private static BattleRoom room(UserB host, BattleStatus status) {
        BattleRoom room = BattleRoom.builder()
                .entryCode(ENTRY_CODE)
                .status(status)
                .durationDays(7)
                .maxParticipants(2)
                .host(host)
                .build();
        room.setBetAmount(BET);
        return room;
    }

    private static BattleParticipant participant(UserB user, BattleRoom room) {
        return BattleParticipant.builder().user(user).room(room).isReady(true).build();
    }

    private static UserB user(Long id) throws Exception {
        UserB u = new UserB("e@x.com", "나", null, "s" + id, "toss", "TOSS");
        Field f = u.getClass().getDeclaredField("id");
        f.setAccessible(true);
        f.set(u, id);
        return u;
    }
}
