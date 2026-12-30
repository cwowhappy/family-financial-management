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

  private static final String INVITATION_CHECK_PATH = "/api/v1/invitations/check";

  private static final String INVITATION_ACCEPT_PATH = "/api/v1/invitations/accept";

  private static final String PASSWORD_RESET_CODE_PATH = "/api/v1/auth/password-reset/code";

  private static final String PASSWORD_RESET_SUBMIT_PATH = "/api/v1/auth/password-reset";

  /** 用例里的客户端地址，和 test-cases/账号安全.md 的一致。 */
  private static final String ADDRESS = "203.0.113.9";

  /** 请求标识：符合 {@code RequestIdFilter} 接受的格式，正文里的 {@code requestId} 和它一致。 */
  private static final String REQUEST_ID = "test-request-id-001";

  /**
   * 和 application.yml 里相同的阈值：登录每分钟 20、注册每分钟 5、查看和接受邀请共用每分钟 10（决策 13）、 找回密码的两条路径各每分钟 10（F-006 设计 5.6
   * 节）。
   */
  private static final int LOGIN_PER_MINUTE = 20;

  private static final int REGISTER_PER_MINUTE = 5;

  private static final int JOIN_PER_MINUTE = 10;

  private static final int PASSWORD_RESET_PER_MINUTE = 10;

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
    InProcessRateLimiter joinLimiter =
        new InProcessRateLimiter(
            JOIN_PER_MINUTE,
            Duration.ofSeconds(60),
            new TestClock(),
            InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
    InProcessRateLimiter passwordResetCodeLimiter =
        new InProcessRateLimiter(
            PASSWORD_RESET_PER_MINUTE,
            Duration.ofSeconds(60),
            new TestClock(),
            InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
    InProcessRateLimiter passwordResetSubmitLimiter =
        new InProcessRateLimiter(
            PASSWORD_RESET_PER_MINUTE,
            Duration.ofSeconds(60),
            new TestClock(),
            InProcessRateLimiter.MAX_TRACKED_ADDRESSES);
    mockMvc =
        MockMvcBuilders.standaloneSetup(
                new AuthController(), new OtherController(), new InvitationController())
            .addFilters(
                new RequestIdFilter(),
                new RateLimitFilter(
                    loginLimiter,
                    registerLimiter,
                    joinLimiter,
                    passwordResetCodeLimiter,
                    passwordResetSubmitLimiter,
                    new RestApiErrorWriter(new ObjectMapper())))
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
  @DisplayName("查看邀请限到每分钟 10 次：前 10 次放行，第 11 次 429（INV-I33 的过滤器部分）")
  void invitationCheckIsLimitedToTenPerMinute() throws Exception {
    // 决策 13：check 不改数据，但对有效的码会返回家庭名称，也是猜码的探针，要限流
    for (int i = 0; i < JOIN_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, INVITATION_CHECK_PATH))
          .andExpect(status().isOk())
          .andExpect(content().string(CONTROLLER_BODY));
    }
    mockMvc
        .perform(postFrom(ADDRESS, INVITATION_CHECK_PATH))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
  }

  @Test
  @DisplayName("接受邀请限到每分钟 10 次：前 10 次放行，第 11 次 429（INV-I34 的过滤器部分）")
  void invitationAcceptIsLimitedToTenPerMinute() throws Exception {
    // 决策 13：接受邀请按客户端地址限流
    for (int i = 0; i < JOIN_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, INVITATION_ACCEPT_PATH))
          .andExpect(status().isOk())
          .andExpect(content().string(CONTROLLER_BODY));
    }
    mockMvc
        .perform(postFrom(ADDRESS, INVITATION_ACCEPT_PATH))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
  }

  @Test
  @DisplayName(
      "查看和接受邀请共用一个计数：check 用掉 6 次、accept 用掉 4 次之后，第 11 次任意一条都是 429 并带 Retry-After（决策 13，INV-I33、INV-I34）")
  void invitationCheckAndAcceptShareOneBudget() throws Exception {
    // 决策 13：两条路径都落在同一个限流器里，共用同一个地址的窗口
    for (int i = 0; i < 6; i++) {
      mockMvc.perform(postFrom(ADDRESS, INVITATION_CHECK_PATH)).andExpect(status().isOk());
    }
    for (int i = 0; i < 4; i++) {
      mockMvc.perform(postFrom(ADDRESS, INVITATION_ACCEPT_PATH)).andExpect(status().isOk());
    }
    mockMvc
        .perform(postFrom(ADDRESS, INVITATION_ACCEPT_PATH))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists(RateLimitFilter.RETRY_AFTER_HEADER))
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    // 换成 check 的第 11 次，一样是 429：同一个计数
    mockMvc
        .perform(postFrom(ADDRESS, INVITATION_CHECK_PATH))
        .andExpect(status().isTooManyRequests());
  }

  @Test
  @DisplayName(
      "带路径参数的查看和接受邀请也计入限流：/api/v1/invitations/check;x=1、accept;x=1 各连发 11 次，第 11 次 429（照 ACC-I22、ACC-I10 的补充的做法）")
  void invitationPathsWithParamsAreRateLimitedToo() throws Exception {
    // 照现有两条路径参数用例的做法：路由用的路径要按“解码之后、去掉路径参数”的口径取，;x=1 和正常路径是同一个接口。
    // 两条路径共用一个限流器，中间把时钟拨过一个窗口（61 秒），两段互不挤占
    for (int i = 0; i < JOIN_PER_MINUTE; i++) {
      mockMvc.perform(postFrom(ADDRESS, INVITATION_CHECK_PATH + ";x=1")).andExpect(status().isOk());
    }
    mockMvc
        .perform(postFrom(ADDRESS, INVITATION_CHECK_PATH + ";x=1"))
        .andExpect(status().isTooManyRequests());

    TestClock.advance(Duration.ofSeconds(61));
    for (int i = 0; i < JOIN_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, INVITATION_ACCEPT_PATH + ";x=1"))
          .andExpect(status().isOk());
    }
    mockMvc
        .perform(postFrom(ADDRESS, INVITATION_ACCEPT_PATH + ";x=1"))
        .andExpect(status().isTooManyRequests());
  }

  @Test
  @DisplayName("找回密码的两条路径各一个限流器：code 用满 10 次后 submit 不受影响，submit 第 11 次 429")
  void passwordResetPathsHaveSeparateLimiters() throws Exception {
    // F-006 设计 5.6 节：两条路径各一个限流器，不共用——发码用满自己的 10 次之后，提交的第 1 次照常到控制器
    for (int i = 0; i < PASSWORD_RESET_PER_MINUTE; i++) {
      mockMvc
          .perform(postFrom(ADDRESS, PASSWORD_RESET_CODE_PATH))
          .andExpect(status().isOk())
          .andExpect(content().string(CONTROLLER_BODY));
    }
    mockMvc
        .perform(postFrom(ADDRESS, PASSWORD_RESET_SUBMIT_PATH))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));

    // submit 自己的窗口：再发 9 次（已用 1 次），第 11 次 429
    for (int i = 1; i < PASSWORD_RESET_PER_MINUTE; i++) {
      mockMvc.perform(postFrom(ADDRESS, PASSWORD_RESET_SUBMIT_PATH)).andExpect(status().isOk());
    }
    mockMvc
        .perform(postFrom(ADDRESS, PASSWORD_RESET_SUBMIT_PATH))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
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
                    new InProcessRateLimiter(
                        JOIN_PER_MINUTE,
                        Duration.ofSeconds(60),
                        new TestClock(),
                        InProcessRateLimiter.MAX_TRACKED_ADDRESSES),
                    new InProcessRateLimiter(
                        PASSWORD_RESET_PER_MINUTE,
                        Duration.ofSeconds(60),
                        new TestClock(),
                        InProcessRateLimiter.MAX_TRACKED_ADDRESSES),
                    new InProcessRateLimiter(
                        PASSWORD_RESET_PER_MINUTE,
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

    @PostMapping(PASSWORD_RESET_CODE_PATH)
    String passwordResetCode() {
      return CONTROLLER_BODY;
    }

    @PostMapping(PASSWORD_RESET_SUBMIT_PATH)
    String passwordResetSubmit() {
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

  /** 查看和接受邀请的测试控制器：真实接口 F-004 才有，用映射到同一路径的控制器验证放行。 */
  @RestController
  static class InvitationController {

    @PostMapping(INVITATION_CHECK_PATH)
    String check() {
      return CONTROLLER_BODY;
    }

    @PostMapping(INVITATION_ACCEPT_PATH)
    String accept() {
      return CONTROLLER_BODY;
    }
  }
}
