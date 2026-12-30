package io.github.cwowhappy.familyfinance.account.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.account.application.PasswordResetService;
import io.github.cwowhappy.familyfinance.shared.api.GlobalExceptionHandler;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * 找回密码两个接口在边缘的参数校验（RST-I04，见 test-cases/找回密码.md）：三条 {@code @NotBlank}、 code 的 6 位
 * {@code @Pattern}、newPassword 的宽松上限（{@code @Size(max = 200)} 照 {@code ChangePasswordRequest}）——
 * 弱口令与同名两类口令规则在应用服务里、查用户之前（设计 2.1 节），7 个字符那一行走到真应用服务才出 {@code password}/{@code SIZE}，放在集成测试（{@code
 * PasswordResetEndpointsIntegrationTest}）。
 *
 * <p>用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler}； standaloneSetup 在 classpath 上有
 * Hibernate Validator 时自动用它，{@code @Valid} 生效（照 {@code AccountControllerValidationTest} 的核实注记）。
 * 两个接口都是公开的，没有 {@code CurrentUser} 参数，不用挂参数解析器。 前后空白的归一化在请求 record 的 compact 构造器里做（设计 1.2.1
 * 节）：用户名和验证码 trim、纯空白归 null， newPassword 不 trim——口令里的空白是有意义的（照 {@code ChangePasswordRequest} 的写法）。
 */
class PasswordResetControllerValidationTest {

  private final PasswordResetService passwordResetService = mock(PasswordResetService.class);

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new PasswordResetController(passwordResetService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
  }

  /** RST-I04 的提交表驱动：正文、明细的字段、约束码和消息（每行只违反一条校验；全部缺失的那一行单独一条用例）。 */
  static Stream<Arguments> invalidSubmitBodies() {
    return Stream.of(
        Arguments.of(
            "{\"code\":\"000001\",\"newPassword\":\"Test-Passw0rd!\"}",
            "username",
            "NOT_BLANK",
            "用户名不能为空"),
        Arguments.of(
            "{\"username\":\"yi01\",\"newPassword\":\"Test-Passw0rd!\"}",
            "code",
            "NOT_BLANK",
            "验证码不能为空"),
        Arguments.of(
            "{\"username\":\"yi01\",\"code\":\"000001\"}", "newPassword", "NOT_BLANK", "密码不能为空"),
        Arguments.of(
            "{\"username\":\"   \",\"code\":\"000001\",\"newPassword\":\"Test-Passw0rd!\"}",
            "username",
            "NOT_BLANK",
            "用户名不能为空"),
        Arguments.of(
            "{\"username\":\"yi01\",\"code\":\"   \",\"newPassword\":\"Test-Passw0rd!\"}",
            "code",
            "NOT_BLANK",
            "验证码不能为空"),
        Arguments.of(
            "{\"username\":\"yi01\",\"code\":\"00000\",\"newPassword\":\"Test-Passw0rd!\"}",
            "code",
            "INVALID_FORMAT",
            "请输入 6 位数字的验证码"),
        Arguments.of(
            "{\"username\":\"yi01\",\"code\":\"000001\",\"newPassword\":\""
                + "x".repeat(201)
                + "\"}",
            "newPassword",
            "SIZE",
            "密码太长"));
  }

  @ParameterizedTest(name = "正文 {0}")
  @MethodSource("invalidSubmitBodies")
  @DisplayName("提交的用户名或验证码缺失、code 格式、超宽松上限：422 VALIDATION_FAILED，明细写明字段、约束码和消息（RST-I04）")
  void invalidSubmitBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code, String message) throws Exception {
    mockMvc
        .perform(
            post(PasswordResetController.PATH_RESET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code))
        .andExpect(jsonPath("$.details[0].message").value(message));

    // 校验失败在进应用服务之前：提交一概没被调到
    verify(passwordResetService, never()).resetPassword(any(), any());
  }

  @Test
  @DisplayName("提交的正文全部缺失：422 VALIDATION_FAILED，三条明细把 username、code、newPassword 都列出（RST-I04）")
  void emptySubmitBodyListsAllThreeViolations() throws Exception {
    mockMvc
        .perform(
            post(PasswordResetController.PATH_RESET)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(3))
        .andExpect(
            jsonPath("$.details[*].field")
                .value(org.hamcrest.Matchers.containsInAnyOrder("username", "code", "newPassword")))
        .andExpect(jsonPath("$.details[*].code").value(org.hamcrest.Matchers.hasItem("NOT_BLANK")));

    verify(passwordResetService, never()).resetPassword(any(), any());
  }

  /** 发码的用户名只有 @NotBlank（格式不合法要在应用服务里归到 phoneMasked = null，RST-I02——不能加 @Pattern）。 */
  static Stream<Arguments> invalidSendCodeBodies() {
    return Stream.of(
        Arguments.of("{}", "用户名不能为空"),
        Arguments.of("{\"username\":\"\"}", "用户名不能为空"),
        Arguments.of("{\"username\":\"   \"}", "用户名不能为空"));
  }

  @ParameterizedTest(name = "正文 {0}")
  @MethodSource("invalidSendCodeBodies")
  @DisplayName("发码的用户名缺失、空、纯空白：422 VALIDATION_FAILED，明细只有 username/NOT_BLANK（RST-I04）")
  void invalidSendCodeBodyIsValidationFailedWithDetail(String body, String message)
      throws Exception {
    mockMvc
        .perform(
            post(PasswordResetController.PATH_CODE)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("username"))
        .andExpect(jsonPath("$.details[0].code").value("NOT_BLANK"))
        .andExpect(jsonPath("$.details[0].message").value(message));

    verify(passwordResetService, never()).sendResetCode(any(), any());
  }

  @Test
  @DisplayName("带空白的合法输入过校验：用户名和验证码 trim 到达应用服务，newPassword 原样到达（不 trim）")
  void paddedInputsAreTrimmedExceptThePassword() throws Exception {
    mockMvc
        .perform(
            post(PasswordResetController.PATH_CODE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\" yi01 \"}"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            post(PasswordResetController.PATH_RESET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"username\":\" yi01 \",\"code\":\" 000001 \",\"newPassword\":\" pass word \"}"))
        .andExpect(status().isOk());

    verify(passwordResetService)
        .sendResetCode(argThat(request -> "yi01".equals(request.username())), any());
    verify(passwordResetService)
        .resetPassword(
            argThat(request ->
                "yi01".equals(request.username())
                    && "000001".equals(request.code())
                    // 口令里的空白是有意义的：原样到达应用服务
                    && " pass word ".equals(request.newPassword())),
            any());
  }
}
