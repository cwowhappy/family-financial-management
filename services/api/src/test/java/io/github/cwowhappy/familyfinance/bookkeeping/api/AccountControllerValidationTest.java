package io.github.cwowhappy.familyfinance.bookkeeping.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.bookkeeping.application.AccountService;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUserArgumentResolver;
import io.github.cwowhappy.familyfinance.shared.api.GlobalExceptionHandler;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

/**
 * 新建账户的请求在接口边缘的校验（ACT-I16、ACT-I16a，见 test-cases/资金账户.md 2.2 节）： 格式的问题由 Bean Validation
 * 拦（明细码用约束的名字，接口设计 5.1 节）， 解析不了的正文是 400（现有处理，和 F-001 相同）。
 *
 * <p>用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler}。 这个版本（Spring Framework 7.0.12）的
 * standaloneSetup 在 classpath 上有 Hibernate Validator 时自动用它（StandaloneConfiguration 走
 * WebMvcConfigurationSupport#mvcValidator 的默认逻辑， 2026-12-27 按字节码核实），所以 {@code @Valid} 生效，不用显式
 * setValidator； 当前用户由参数解析器按类型从安全上下文取，这里也手动挂上。
 */
class AccountControllerValidationTest {

  private static final String PATH = "/api/v1/ledgers/{ledgerId}/accounts";

  private final AccountService accountService = mock(AccountService.class);

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new AccountController(accountService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
            .build();
    // 当前用户：独立环境里过滤器不跑，直接放进安全上下文（参数解析器从这里取）
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                new CurrentUser(UUID.randomUUID(), UUID.randomUUID(), false), null));
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  /** ACT-I16 的表驱动：每行一次请求、只违反一条校验，断言明细里对应的字段和约束名。 */
  static Stream<org.junit.jupiter.params.provider.Arguments> invalidBodies() {
    String twentyOne = "二".repeat(21);
    String sixtyFive = "i".repeat(65);
    return Stream.of(
        org.junit.jupiter.params.provider.Arguments.of("{\"name\":\"\"}", "name", "NOT_BLANK"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"" + twentyOne + "\"}", "name", "SIZE"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"招行\",\"type\":\"CREDIT_CARD\",\"creditLimit\":\"0\"}",
            "creditLimit",
            "POSITIVE"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"招行\",\"type\":\"CREDIT_CARD\",\"statementDay\":0}", "statementDay", "MIN"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"招行\",\"type\":\"CREDIT_CARD\",\"dueDay\":29}", "dueDay", "MAX"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"招行\",\"type\":\"CREDIT_CARD\",\"minPaymentRatio\":\"1.5\"}",
            "minPaymentRatio",
            "DECIMAL_MAX"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"现金\",\"icon\":\"" + sixtyFive + "\"}", "icon", "SIZE"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidBodies")
  @DisplayName("格式不对的请求是 422 VALIDATION_FAILED，明细里写明字段和约束名（ACT-I16）")
  void invalidBodyIsValidationFailedWithConstraintDetail(String body, String field, String code)
      throws Exception {
    mockMvc
        .perform(
            post(PATH, UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：不落库
    verify(accountService, never()).create(any(), any(), any());
  }

  @Test
  @DisplayName("解析不了的正文是 400 BAD_REQUEST：日期格式不对、不是合法的 JSON 都一样（ACT-I16a）")
  void unreadableBodyIsBadRequest() throws Exception {
    mockMvc
        .perform(
            post(PATH, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"现金\",\"openingDate\":\"2026-13-01\"}"))
        .andExpect(status().is(400))
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    mockMvc
        .perform(
            post(PATH, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not json"))
        .andExpect(status().is(400))
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    verify(accountService, never()).create(any(), any(), any());
  }

  @Test
  @DisplayName("合法的请求放行到应用服务")
  void validBodyReachesTheService() throws Exception {
    mockMvc.perform(
        post(PATH, UUID.randomUUID())
            .contentType(MediaType.APPLICATION_JSON)
            .content(new ObjectMapper().writeValueAsString(java.util.Map.of("name", "现金"))));

    verify(accountService).create(any(), any(), any());
  }
}
