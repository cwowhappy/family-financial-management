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
 * 新建账户的请求在接口边缘的校验（ACT-I16、ACT-I16a、ACT-I50，见 test-cases/资金账户.md 2.2 节）： 格式的问题由 Bean Validation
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

  /** ACT-I16 和 ACT-I50 的表驱动：每行一次请求、只违反一条校验，断言明细里对应的字段和约束名。 */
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
            "{\"name\":\"现金\",\"icon\":\"" + sixtyFive + "\"}", "icon", "SIZE"),
        // ACT-I50（列精度）：opening_balance、credit_limit 是 numeric(19,4)（整数 15、小数 4），超位被 DIGITS 拦
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"现金\",\"openingBalance\":\"1234567890123456\"}",
            "openingBalance",
            "DIGITS"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"现金\",\"openingBalance\":\"0.00005\"}", "openingBalance", "DIGITS"),
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"招行\",\"type\":\"CREDIT_CARD\",\"creditLimit\":\"10000.00001\"}",
            "creditLimit",
            "DIGITS"),
        // min_payment_ratio 是 numeric(9,6)：小数第 7 位被 DIGITS 拦（整数位归 @DecimalMin/@DecimalMax 管）
        org.junit.jupiter.params.provider.Arguments.of(
            "{\"name\":\"招行\",\"type\":\"CREDIT_CARD\",\"minPaymentRatio\":\"0.1234567\"}",
            "minPaymentRatio",
            "DIGITS"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidBodies")
  @DisplayName("格式不对的请求是 422 VALIDATION_FAILED，明细里写明字段和约束名（ACT-I16、ACT-I50）")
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
  @DisplayName("列精度边界上的样本放行（ACT-I50 的边界）：四位小数、带尾零、科学计数法的 JSON 数字都到得了应用服务")
  void boundaryAmountsPassValidation() throws Exception {
    // "0.0001"：小数恰好 4 位；"1.2300"：尾零算在 scale 里仍是 4 位；1E+2：JSON 数字，scale 是 -2（整数部分 3 位）
    // DTO 的 @Digits(fraction = 4) 是列精度的兜底，币种的规则更严、在应用服务核（BAL-I05）——4 位在集成层会被
    // ACT_AMOUNT_SCALE_EXCEEDED 拦下，这里替身放行
    // 替身的 create 返回 null：201（空正文）就是“校验放行了”的凭据，被 DIGITS 拦下时是 422
    String[] bodies = {
      "{\"name\":\"现金\",\"openingBalance\":\"0.0001\"}",
      "{\"name\":\"现金\",\"openingBalance\":\"1.2300\"}",
      "{\"name\":\"现金\",\"openingBalance\":1E+2}",
    };
    for (String body : bodies) {
      mockMvc
          .perform(
              post(PATH, UUID.randomUUID()).contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isCreated());
    }
    verify(accountService, org.mockito.Mockito.times(3)).create(any(), any(), any());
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
