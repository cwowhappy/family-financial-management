package io.github.cwowhappy.familyfinance.account.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.account.application.AccountSecurityService;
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
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 账号安全三个接口在边缘的参数校验（BND-I04，见 test-cases/绑定与解绑.md 第 3 章）：手机号和验证码的格式问题由 请求对象上的 Bean Validation
 * 拦（{@code @NotBlank} 加 {@code @Pattern}），明细码用约束的名字——{@code Pattern} 按接口设计的口径输出 {@code
 * INVALID_FORMAT}，消息“请输入正确的手机号”。
 *
 * <p>前后空白的归一化在请求 record 的 compact 构造器里做（设计 1.2.1 节）：纯空白归一成 {@code null} 之后三种缺失输入都只违反
 * {@code @NotBlank}、只有一条明细；带空白的合法号码过校验，trim 后的形式到达应用服务。 {@link AccountSecurityService} 用 Mockito
 * 替身——校验失败在进应用服务之前，业务一概走不到。 用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link
 * GlobalExceptionHandler}；独立环境里没有安全过滤链， 401、跨站、限流这些不在这里（在集成测试里）。
 */
class AccountSecurityValidationTest {

  private final AccountSecurityService accountSecurityService = mock(AccountSecurityService.class);

  private MockMvc mockMvc;

  private UUID userId;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new AccountSecurityController(accountSecurityService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
            .build();
    // 当前用户：独立环境里过滤器不跑，直接放进安全上下文（参数解析器从这里取）
    userId = UUID.randomUUID();
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                new CurrentUser(userId, UUID.randomUUID(), false), null));
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  /** BND-I04 的发码表驱动：正文、明细的字段和约束码（每行只违反一条校验）。 */
  static Stream<Arguments> invalidSendCodeBodies() {
    return Stream.of(
        Arguments.of("{}", "phone", "NOT_BLANK", "手机号不能为空"),
        Arguments.of("{\"phone\":\"\"}", "phone", "NOT_BLANK", "手机号不能为空"),
        Arguments.of("{\"phone\":\"   \"}", "phone", "NOT_BLANK", "手机号不能为空"),
        Arguments.of("{\"phone\":\"12812345678\"}", "phone", "INVALID_FORMAT", "请输入正确的手机号"),
        Arguments.of("{\"phone\":\"1381234567\"}", "phone", "INVALID_FORMAT", "请输入正确的手机号"),
        Arguments.of("{\"phone\":\"138123456789\"}", "phone", "INVALID_FORMAT", "请输入正确的手机号"));
  }

  @ParameterizedTest(name = "正文 {0}")
  @MethodSource("invalidSendCodeBodies")
  @DisplayName("发码的手机号缺失、空、纯空白、第二位是 2、10 位、12 位：422 VALIDATION_FAILED，明细写明字段、约束码和消息（BND-I04）")
  void invalidSendCodeBodyIsValidationFailedWithDetail(
      String body, String field, String code, String message) throws Exception {
    mockMvc
        .perform(
            post(AccountSecurityController.PATH_PHONE_CODE)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code))
        .andExpect(jsonPath("$.details[0].message").value(message));

    // 校验失败在进应用服务之前：发码一概没被调到
    verify(accountSecurityService, never()).sendPhoneCode(eq(userId), any(), any());
  }

  @Test
  @DisplayName("前后带空白的合法号码过校验：trim 在请求 record 的 compact 构造器里做，应用服务收到 13900000002（BND-I04）")
  void paddedValidPhoneIsTrimmedBeforeReachingTheService() throws Exception {
    mockMvc
        .perform(
            post(AccountSecurityController.PATH_PHONE_CODE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\" 13900000002 \"}"))
        .andExpect(status().isOk());

    verify(accountSecurityService)
        .sendPhoneCode(
            eq(userId), argThat(request -> "13900000002".equals(request.phone())), any());
  }

  /** BND-I04 的绑定提交表驱动：缺 code、空白 code、5 位、字母。 */
  static Stream<Arguments> invalidBindBodies() {
    return Stream.of(
        Arguments.of("{\"phone\":\"13900000002\"}", "code", "NOT_BLANK", "验证码不能为空"),
        Arguments.of(
            "{\"phone\":\"13900000002\",\"code\":\"   \"}", "code", "NOT_BLANK", "验证码不能为空"),
        Arguments.of(
            "{\"phone\":\"13900000002\",\"code\":\"00000\"}",
            "code",
            "INVALID_FORMAT",
            "请输入 6 位数字的验证码"),
        Arguments.of(
            "{\"phone\":\"13900000002\",\"code\":\"abcdef\"}",
            "code",
            "INVALID_FORMAT",
            "请输入 6 位数字的验证码"));
  }

  @ParameterizedTest(name = "正文 {0}")
  @MethodSource("invalidBindBodies")
  @DisplayName("绑定提交缺 code、空白、5 位、字母：422 VALIDATION_FAILED，明细的字段是 code（BND-I04）")
  void invalidBindBodyIsValidationFailedWithDetail(
      String body, String field, String code, String message) throws Exception {
    mockMvc
        .perform(
            post(AccountSecurityController.PATH_PHONE)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code))
        .andExpect(jsonPath("$.details[0].message").value(message));

    // 校验失败在进应用服务之前：绑定一概没被调到
    verify(accountSecurityService, never()).bindPhone(eq(userId), any(), any());
  }
}
