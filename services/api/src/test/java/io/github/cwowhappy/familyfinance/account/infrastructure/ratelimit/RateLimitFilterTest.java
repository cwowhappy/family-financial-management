package io.github.cwowhappy.familyfinance.account.infrastructure.ratelimit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import io.github.cwowhappy.familyfinance.support.TestClock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * 限流过滤器的测试（ACC-I10、ACC-I22、SEC-I07，设计 2.4 节第 1 个）：只管注册和登录这两个接口，超限时写出 429、{@code Retry-After}
 * 和统一的错误正文，其余的请求照常放行。
 *
 * <p>用独立环境的 MockMvc，不启动整个服务，用映射到同一路径的测试控制器代替真实的控制器。 正文里的 {@code requestId} 由 {@link
 * RequestIdFilter} 放进日志的上下文，所以独立环境里先加它。
 */
class RateLimitFilterTest {

  /** 控制器返回的正文，用来断言请求有没有到达控制器。 */
  private static final String CONTROLLER_BODY = "controller-reached";

  private static final String LOGIN_PATH = "/api/v1/auth/login";

  private static final String REGISTER_PATH = "/api/v1/auth/register";

  private static final String OTHER_PATH = "/api/v1/auth/other";

  /** 用例里的客户端地址，和 test-cases/账号安全.md 的一致。 */
  private static final String ADDRESS = "203.0.113.9";

  /** 请求标识：符合 {@code RequestIdFilter} 接受的格式，正文里的 {@code requestId} 和它一致。 */
  private static final String REQUEST_ID = "test-request-id-001";

  /** 和 application.yml 里相同的阈值：登录每分钟 20、注册每分钟 5。 */
  private static final int LOGIN_PER_MINUTE = 20;

  private static final int REGISTER_PER_MINUTE = 5;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    InProcessRateLimiter loginLimiter =
        new InProcessRateLimiter(
            LOGIN_PER_MINUTE,
            Duration.ofSeconds(60),
            new TestClock(),
            InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
    InProcessRateLimiter registerLimiter =
        new InProcessRateLimiter(
            REGISTER_PER_MINUTE,
            Duration.ofSeconds(60),
            new TestClock(),
            InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
    mockMvc =
        MockMvcBuilders.standaloneSetup(new AuthController(), new OtherController())
            .addFilters(
                new RequestIdFilter(),
                new RateLimitFilter(
                    loginLimiter, registerLimiter, new RestApiErrorWriter(new ObjectMapper())))
            .build();
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("注册限到每分钟 5 次：前 5 次放行，第 6 次 429")
  void registerIsLimitedToFivePerMinute() throws Exception {
    // ACC-I10（安全设计第 11 章，验收 20）
    for (int i = 0; i < REGISTER_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, REGISTER_PATH))
          .andExpect(status().isOk())
          .andExpect(content().string(CONTROLLER_BODY));
    }
    mockMvc.perform(postFrom(ADDRESS, REGISTER_PATH)).andExpect(status().isTooManyRequests());
  }

  @Test
  @DisplayName("登录限到每分钟 20 次：前 20 次放行，第 21 次 429")
  void loginIsLimitedToTwentyPerMinute() throws Exception {
    // ACC-I22（安全设计第 11 章，验收 20）
    for (int i = 0; i < LOGIN_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, LOGIN_PATH))
          .andExpect(status().isOk())
          .andExpect(content().string(CONTROLLER_BODY));
    }
    mockMvc.perform(postFrom(ADDRESS, LOGIN_PATH)).andExpect(status().isTooManyRequests());
  }

  @Test
  @DisplayName("超限的响应：Retry-After 在 1 到 60 之间，正文是统一的错误格式")
  void limitResponseHasRetryAfterAndEnvelope() throws Exception {
    // SEC-I07（设计 2.4 节，接口设计 5.2 节）：先耗尽注册的额度，第 6 次看超限的响应
    for (int i = 0; i < REGISTER_PER_MINUTE; i++) {
      mockMvc.perform(postFrom(ADDRESS, REGISTER_PATH)).andExpect(status().isOk());
    }
    // 拨过 31 秒：窗口还剩 29 秒，Retry-After 是 1 到 60 之间的整数
    TestClock.advance(Duration.ofSeconds(31));
    mockMvc
        .perform(postFrom(ADDRESS, REGISTER_PATH))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().string(RateLimitFilter.RETRY_AFTER_HEADER, "29"))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
        .andExpect(jsonPath("$.message").value("请求太频繁，请稍后再试"))
        .andExpect(jsonPath("$.requestId").value(REQUEST_ID));
  }

  @Test
  @DisplayName("其余的路径不限流：超过注册的阈值也照常到控制器")
  void otherPathsAreNotLimited() throws Exception {
    for (int i = 0; i <= REGISTER_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, OTHER_PATH))
          .andExpect(status().isOk())
          .andExpect(content().string(CONTROLLER_BODY));
    }
  }

  @Test
  @DisplayName("带路径参数的登录路径也计入限流：/api/v1/auth/login;x=1 连发 21 次，第 21 次 429（分支评审补充，ACC-I22 只发正常路径）")
  void loginPathWithParamsIsRateLimitedToo() throws Exception {
    // 分支评审补充（问题 2）：路由用的路径要按“解码之后、去掉路径参数”的口径取，;x=1 和正常路径是同一个接口
    for (int i = 0; i < LOGIN_PER_MINUTE; i++) {
      mockMvc.perform(postFrom(ADDRESS, "/api/v1/auth/login;x=1")).andExpect(status().isOk());
    }
    mockMvc
        .perform(postFrom(ADDRESS, "/api/v1/auth/login;x=1"))
        .andExpect(status().isTooManyRequests());
  }

  @Test
  @DisplayName("带路径参数的注册路径也计入限流：/api/v1/auth/register;x=1 连发 6 次，第 6 次 429（分支评审补充，ACC-I10 只发正常路径）")
  void registerPathWithParamsIsRateLimitedToo() throws Exception {
    for (int i = 0; i < REGISTER_PER_MINUTE; i++) {
      mockMvc.perform(postFrom(ADDRESS, "/api/v1/auth/register;x=1")).andExpect(status().isOk());
    }
    mockMvc
        .perform(postFrom(ADDRESS, "/api/v1/auth/register;x=1"))
        .andExpect(status().isTooManyRequests());
  }

  @Test
  @DisplayName("限流器出了预料之外的异常：500、INTERNAL_ERROR 的统一错误结构（分支评审补充，轻微问题 3）")
  void limiterFailureReturnsUnifiedInternalError() throws Exception {
    // 分支评审补充（轻微问题 3）：过滤器排在 ExceptionTranslationFilter 的上游，自己抛出的异常没有人接，
    // 会漏出容器的错误页；在这里按统一的错误结构写出 500（口径和 GlobalExceptionHandler 的未知异常一致）
    Clock brokenClock =
        new Clock() {
          @Override
          public Instant instant() {
            throw new IllegalStateException("模拟限流器故障");
          }

          @Override
          public ZoneId getZone() {
            return ZoneOffset.UTC;
          }

          @Override
          public Clock withZone(ZoneId zone) {
            return this;
          }
        };
    MockMvc broken =
        MockMvcBuilders.standaloneSetup(new AuthController())
            .addFilters(
                new RequestIdFilter(),
                new RateLimitFilter(
                    new InProcessRateLimiter(
                        LOGIN_PER_MINUTE,
                        Duration.ofSeconds(60),
                        brokenClock,
                        InProcessRateLimiter.MAX_TRACKED_ADDRESSES),
                    new InProcessRateLimiter(
                        REGISTER_PER_MINUTE,
                        Duration.ofSeconds(60),
                        new TestClock(),
                        InProcessRateLimiter.MAX_TRACKED_ADDRESSES),
                    new RestApiErrorWriter(new ObjectMapper())))
            .build();

    broken
        .perform(postFrom(ADDRESS, LOGIN_PATH))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("服务端出了问题，请稍后再试"))
        .andExpect(jsonPath("$.requestId").value(REQUEST_ID));
  }

  /** 从给定的客户端地址发出的 POST（独立环境里没有代理，地址直接设在请求上）。 */
  private static MockHttpServletRequestBuilder postFrom(String address, String path) {
    return post(path)
        .header(RequestIdFilter.HEADER, REQUEST_ID)
        .with(request -> {
          request.setRemoteAddr(address);
          return request;
        });
  }

  /** 登录和注册的测试控制器：不启动整个服务，用映射到同一路径的测试控制器验证过滤器。 */
  @RestController
  static class AuthController {

    @PostMapping(LOGIN_PATH)
    String login() {
      return CONTROLLER_BODY;
    }

    @PostMapping(REGISTER_PATH)
    String register() {
      return CONTROLLER_BODY;
    }
  }

  /** 其余路径的测试控制器。 */
  @RestController
  static class OtherController {

    @PostMapping(OTHER_PATH)
    String other() {
      return CONTROLLER_BODY;
    }
  }
}
