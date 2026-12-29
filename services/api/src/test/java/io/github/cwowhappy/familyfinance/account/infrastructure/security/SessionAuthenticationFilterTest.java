package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.account.application.SessionService;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import io.github.cwowhappy.familyfinance.support.TestClock;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * 会话认证过滤器的测试（分支评审补充，轻微问题 3）：认证用的仓储出了预料之外的异常（例如数据库不可用）时， 响应是统一的 500、{@code
 * INTERNAL_ERROR}，不再漏出容器的错误页—— 过滤器排在 {@code ExceptionTranslationFilter} 的上游，抛出的异常没有人接。
 *
 * <p>用独立环境的 MockMvc，不启动整个服务：会话和用户的仓储用替身，令牌用合法格式的假值（{@code fromCookie} 只看格式， 仓储在按散列值查询时抛异常）。
 */
class SessionAuthenticationFilterTest {

  /** 请求标识：符合 {@code RequestIdFilter} 接受的格式，正文里的 {@code requestId} 和它一致。 */
  private static final String REQUEST_ID = "test-request-id-001";

  /** 合法格式的令牌：32 字节的 base64url。 */
  private static final String TOKEN =
      Base64.getUrlEncoder().withoutPadding().encodeToString(new byte[32]);

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup()
            .addFilters(
                new RequestIdFilter(),
                new SessionAuthenticationFilter(
                    new ThrowingSessionRepository(),
                    new UnusedUserRepository(),
                    new UnusedSessionService(),
                    new TestClock(),
                    new RestApiErrorWriter(new ObjectMapper())))
            .build();
  }

  @Test
  @DisplayName("认证的仓储出了预料之外的异常：500、INTERNAL_ERROR 的统一错误结构（分支评审补充，轻微问题 3）")
  void repositoryFailureReturnsUnifiedInternalError() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/users/me")
                .header(RequestIdFilter.HEADER, REQUEST_ID)
                .cookie(new Cookie(SessionCookies.NAME, TOKEN)))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("服务端出了问题，请稍后再试"))
        .andExpect(jsonPath("$.requestId").value(REQUEST_ID));
  }

  /** 会话仓储的替身：按散列值查询时抛出预料之外的异常（模拟存储不可用），其余方法走不到。 */
  private static final class ThrowingSessionRepository implements SessionRepository {

    @Override
    public Optional<Session> findByTokenHash(byte[] tokenHash) {
      throw new IllegalStateException("模拟会话存储不可用");
    }

    @Override
    public Session save(Session session) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public List<Session> findUsableByUserId(UUID userId, Instant now) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public Optional<Session> findByIdAndUserId(UUID id, UUID userId) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public int revokeAllByUserId(UUID userId, Instant at) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public int revokeOthers(UUID userId, UUID keepSessionId, Instant at) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public int touch(UUID sessionId, Instant now) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public int deleteEndedBefore(Instant threshold) {
      throw new UnsupportedOperationException("这条用例走不到");
    }
  }

  /** 用户仓储的替身：这条用例走不到任何方法（会话查询先抛异常）。 */
  private static final class UnusedUserRepository implements UserRepository {

    @Override
    public User save(User user) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public Optional<User> findById(UUID id) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public Optional<User> findByUsername(Username username) {
      throw new UnsupportedOperationException("这条用例走不到");
    }

    @Override
    public Optional<User> findByPhoneBlindIndex(String phoneBlindIndex) {
      return Optional.empty();
    }

    @Override
    public Optional<User> findByWechatOpenid(String openid) {
      return Optional.empty();
    }

    @Override
    public List<User> findByIds(Collection<UUID> ids) {
      throw new UnsupportedOperationException("这条用例走不到");
    }
  }

  /** 会话服务的替身：这条用例走不到任何方法（会话查询先抛异常）。 */
  private static final class UnusedSessionService extends SessionService {

    UnusedSessionService() {
      super(null, null, null);
    }
  }
}
