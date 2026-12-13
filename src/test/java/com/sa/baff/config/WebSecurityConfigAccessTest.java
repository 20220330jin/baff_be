package com.sa.baff.config;

import com.sa.baff.api.GoalsRestController;
import com.sa.baff.api.NoticeRestController;
import com.sa.baff.api.WeightRestController;
import com.sa.baff.handler.OAuth2SuccessHandler;
import com.sa.baff.provider.JwtProvider;
import com.sa.baff.repository.NoticeRepository;
import com.sa.baff.service.GoalsService;
import com.sa.baff.service.RewardService;
import com.sa.baff.service.WeightService;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** M-049 — /api 는 로그인이 기본, 비로그인 허용 목록만 열린다 */
@WebMvcTest(controllers = {NoticeRestController.class, GoalsRestController.class, WeightRestController.class})
@Import({WebSecurityConfig.class, JwtAuthenticationFilter.class})
class WebSecurityConfigAccessTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private JwtProvider jwtProvider;
    @MockitoBean private DefaultOAuth2UserService oAuth2UserService;
    @MockitoBean private OAuth2SuccessHandler oAuth2SuccessHandler;
    @MockitoBean private NoticeRepository noticeRepository;
    @MockitoBean private GoalsService goalsService;
    @MockitoBean private WeightService weightService;
    @MockitoBean private RewardService rewardService;

    private static final String TOKEN = "valid-token";

    @Test
    @DisplayName("비로그인도 허용 목록(공지 · 홈 회원 통계)은 볼 수 있다")
    void anonymousCanReadPublicPaths() throws Exception {
        mockMvc.perform(get("/api/notices")).andExpect(status().isOk());
        mockMvc.perform(get("/api/weight/getWeightDataForDashboard")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("비로그인은 목표 삭제 · 남의 체중 조회를 못 한다")
    void anonymousIsBlockedElsewhere() throws Exception {
        mockMvc.perform(post("/api/goals/deleteGoal/1")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/weight/getBattleWeightHistory")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/goals/getGoalsList")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("로그인하면 목표 삭제 요청이 컨트롤러까지 간다")
    void authenticatedPasses() throws Exception {
        when(jwtProvider.validate(TOKEN)).thenReturn("toss_42");
        when(jwtProvider.getRole(TOKEN)).thenReturn("USER");

        mockMvc.perform(post("/api/goals/deleteGoal/1").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("지운 테스트 체중 목록 API 는 더 이상 없다")
    void removedTestEndpointIsGone() throws Exception {
        when(jwtProvider.validate(TOKEN)).thenReturn("toss_42");
        when(jwtProvider.getRole(TOKEN)).thenReturn("USER");

        mockMvc.perform(get("/api/weight/testWeightList").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("허용 목록 GET · POST 는 비로그인이어도 보안에서 막히지 않는다")
    void everyPublicPathPassesSecurity() throws Exception {
        for (String path : WebSecurityConfig.PUBLIC_GET_PATHS) {
            assertPassesSecurity(get(path.replace("**", "1")));
        }
        for (String path : WebSecurityConfig.PUBLIC_POST_PATHS) {
            assertPassesSecurity(post(path));
        }
    }

    /** 403 이 아니면 통과 — 컨트롤러 안에서 난 예외(데이터 없음 등)도 보안은 통과한 것 */
    private void assertPassesSecurity(MockHttpServletRequestBuilder request) throws Exception {
        try {
            mockMvc.perform(request).andExpect(status().is(not(403)));
        } catch (ServletException reachedController) {
            // 보안 필터를 지나 컨트롤러가 던진 예외
        }
    }

    @Test
    @DisplayName("허용 목록 경로라도 다른 메서드는 로그인이 필요하다")
    void publicGetPathDoesNotOpenPost() throws Exception {
        mockMvc.perform(post("/api/notices")).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("일반 사용자는 관리자 API 를 못 쓴다")
    void userCannotCallAdmin() throws Exception {
        when(jwtProvider.validate(TOKEN)).thenReturn("toss_42");
        when(jwtProvider.getRole(TOKEN)).thenReturn("USER");

        mockMvc.perform(get("/api/admin/dashboard/stats").header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isForbidden());
    }
}
