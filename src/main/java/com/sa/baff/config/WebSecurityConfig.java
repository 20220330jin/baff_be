package com.sa.baff.config;

import com.sa.baff.handler.OAuth2SuccessHandler;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Configurable;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpMethod;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.config.annotation.web.configurers.HttpBasicConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.io.IOException;

@Configurable
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class WebSecurityConfig {
    private final DefaultOAuth2UserService oAuth2UserService;
      private final OAuth2SuccessHandler oAuth2SuccessHandler;
      // JWT 인증을 처리하기 위해 직접 구현한 필터를 의존성으로 주입받습니다.
      private final JwtAuthenticationFilter jwtAuthenticationFilter;

      /** M-049 — 로그인 없이 부르는 POST (로그인 · 계정 연결 · 로그아웃) */
      static final String[] PUBLIC_POST_PATHS = {
              "/api/toss/login",
              "/api/auth/google/mobile",
              "/api/account/link/prepare",
              "/api/account/link/confirm",
              "/api/user/logout",
      };

      /** M-049 — 로그인 없이 부르는 GET (토스 둘러보기 화면 · 웹 로그인 확인) */
      static final String[] PUBLIC_GET_PATHS = {
              "/api/review/getReviewList",
              "/api/review/getReviewCommentList/**",
              "/api/weight/getWeightDataForDashboard",
              "/api/notices",
              "/api/notices/**",
              "/api/config/feature-access",
              "/api/ad/config/**",
              "/api/ad/reward-ad-config",
              "/api/self-banners/**",
              "/api/user/me",
              "/api/user/cron",
      };

      @Bean
      protected SecurityFilterChain configure(HttpSecurity httpSecurity) throws Exception {
          httpSecurity
                  // CORS(Cross-Origin Resource Sharing) 설정을 활성화합니다. (이 부분은 기존 설정을 유지합니다)
                  .cors(cors -> cors
                          .configurationSource(configurationSource()))
                  // CSRF(Cross-Site Request Forgery) 보호 기능을 비활성화합니다. JWT를 사용하는 경우 일반적으로 비활성화합니다.
                  .csrf(CsrfConfigurer::disable)
                  // HTTP Basic 인증을 비활성화합니다.
                  .httpBasic(HttpBasicConfigurer::disable)
                  // 세션을 상태 없이(stateless) 관리하도록 설정합니다. JWT 기반 인증에서는 서버가 세션을 유지할 필요가 없습니다.
                  .sessionManagement(sessionManagement -> sessionManagement
                          .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                  /**
                   * HTTP 요청에 대한 접근 권한을 설정합니다.
                   * antMatchers 대신 requestMatchers를 사용합니다.
                   */
                  .authorizeHttpRequests(authorize -> authorize
                          .requestMatchers("/api/admin/**").hasRole("ADMIN")
                          // 정식 오픈 전까지 ADMIN 전용 (2026-04-22 긴급 제한, S3 Phase 3)
                          .requestMatchers("/api/account/link/issue-token", "/api/account/link/dismiss-banner").hasRole("ADMIN")
                          // M-049: 비로그인 허용 목록 — 로그인 · 연결 흐름 · 토스 콜백 (위키 api-security.md §2)
                          .requestMatchers(HttpMethod.POST, PUBLIC_POST_PATHS).permitAll()
                          .requestMatchers("/api/toss/unlink-callback").permitAll()
                          // M-049: 비로그인 허용 목록 — 토스 둘러보기 · 웹 로그인 확인 읽기
                          .requestMatchers(HttpMethod.GET, PUBLIC_GET_PATHS).permitAll()
                          // M-049: 그 밖 /api 는 로그인 필수 (토큰 없음 → 403 FailedAuthenticationEntryPoint)
                          .requestMatchers("/api/**").authenticated()
                          .anyRequest().permitAll()
                  )
                  /**
                   * OAuth2 소셜 로그인을 설정합니다.
                   * 로그인 성공 시의 처리와 사용자 정보 로드 방법을 지정합니다.
                   */
                  .oauth2Login(oauth2 -> oauth2
                          .userInfoEndpoint(endpoint -> endpoint
                                  .userService(oAuth2UserService))
                          .successHandler(oAuth2SuccessHandler))
                  /**
                   * 인증 과정에서 발생하는 예외를 처리할 핸들러를 설정합니다.
                   * 여기서는 인증 실패 시 'FailedAuthenticationEntryPoint'가 동작합니다.
                   */
                  .exceptionHandling(exceptionHandling -> exceptionHandling
                          .authenticationEntryPoint(new FailedAuthenticationEntryPoint()))
                  /**

                   * 가장 중요한 부분입니다.
                   * 직접 구현한 JwtAuthenticationFilter를 Spring Security의 기본 필터인 UsernamePasswordAuthenticationFilter 앞에 추가합니다.
                   * 이렇게 함으로써, 모든 API 요청이 컨트롤러에 도달하기 전에 이 필터를 거치게 되어 JWT 유효성 검사가 먼저 수행됩니다.
                   */
                  .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

          return httpSecurity.build();
      }

      // CORS 설정
      @Bean
      protected CorsConfigurationSource configurationSource(){
          CorsConfiguration corsConfiguration = new CorsConfiguration();
          corsConfiguration.addAllowedHeader("*");
          corsConfiguration.addAllowedMethod("*");
          corsConfiguration.setAllowCredentials(true);
          corsConfiguration.addAllowedOrigin("http://localhost:5173");
          corsConfiguration.addAllowedOrigin("http://192.168.139.167:5173");
          corsConfiguration.addAllowedOrigin("http://192.168.35.214:5173");
          corsConfiguration.addAllowedOrigin("http://localhost:5174");
          corsConfiguration.addAllowedOrigin("https://baff-fe.vercel.app");
          corsConfiguration.addAllowedOrigin("https://change-up.me");
          corsConfiguration.addAllowedOrigin("https://www.change-up.me");
          // Toss 미니앱 (SDK 2.x — 롤백 대비 병존)
          corsConfiguration.addAllowedOrigin("https://changeup.apps.tossmini.com");
          corsConfiguration.addAllowedOrigin("https://changeup.private-apps.tossmini.com");
          // Toss 미니앱 (SDK 3.x — apps. -> web. 서브도메인 변경. 미등록 시 API 전면 차단)
          corsConfiguration.addAllowedOrigin("https://changeup.web.tossmini.com");
          corsConfiguration.addAllowedOrigin("https://changeup.private-web.tossmini.com");

          UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
          source.registerCorsConfiguration("/**", corsConfiguration);

          return source;
      }
  }
  /**
   * 실패시 반환 코드 작업
   */
  class FailedAuthenticationEntryPoint implements AuthenticationEntryPoint {

      @Override
      public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException) throws IOException, ServletException {
          response.setContentType("application/json");
          response.setStatus(HttpServletResponse.SC_FORBIDDEN);
          // {"code": "NP", "message": "No Permission"}
          response.getWriter().write("{\"code\": \"NP\", \"message\": \"No Permission\"}");
      }
}
