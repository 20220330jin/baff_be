package com.sa.baff.service;

import com.sa.baff.domain.UserB;
import com.sa.baff.model.dto.UserBDto;
import com.sa.baff.repository.UserRepository;
import com.sa.baff.service.account.AccountLinkedUserResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** M-049 — 프로필 조회는 본인일 때만 이메일을 싣는다 */
@ExtendWith(MockitoExtension.class)
class UserServiceImplProfileInfoTest {

    @Mock private UserRepository userRepository;
    @Mock private AccountLinkedUserResolver accountLinkedUserResolver;

    @InjectMocks private UserServiceImpl userService;

    private static final Long USER_ID = 42L;
    private static final String EMAIL = "me@example.com";

    private UserBDto.getUserInfo stored() {
        return new UserBDto.getUserInfo(USER_ID, "나", EMAIL, null, LocalDateTime.now(), "toss");
    }

    @Test
    @DisplayName("본인 프로필이면 이메일을 싣는다")
    void ownProfileKeepsEmail() {
        UserB me = mock(UserB.class);
        when(me.getId()).thenReturn(USER_ID);
        when(accountLinkedUserResolver.resolveActiveUserBySocialId("s42")).thenReturn(Optional.of(me));
        when(userRepository.getUserInfoForProfile(USER_ID)).thenReturn(stored());

        assertThat(userService.getUserInfoForProfile(USER_ID, "s42").getEmail()).isEqualTo(EMAIL);
    }

    @Test
    @DisplayName("남의 프로필이면 이메일을 빼고 나머지는 준다")
    void othersProfileHidesEmail() {
        UserB other = mock(UserB.class);
        when(other.getId()).thenReturn(99L);
        when(accountLinkedUserResolver.resolveActiveUserBySocialId("s99")).thenReturn(Optional.of(other));
        when(userRepository.getUserInfoForProfile(USER_ID)).thenReturn(stored());

        UserBDto.getUserInfo info = userService.getUserInfoForProfile(USER_ID, "s99");

        assertThat(info.getEmail()).isNull();
        assertThat(info.getNickname()).isEqualTo("나");
    }

    @Test
    @DisplayName("로그인하지 않았으면 이메일을 뺀다")
    void anonymousHidesEmail() {
        when(accountLinkedUserResolver.resolveActiveUserBySocialId(null)).thenReturn(Optional.empty());
        when(userRepository.getUserInfoForProfile(USER_ID)).thenReturn(stored());

        assertThat(userService.getUserInfoForProfile(USER_ID, null).getEmail()).isNull();
    }
}
