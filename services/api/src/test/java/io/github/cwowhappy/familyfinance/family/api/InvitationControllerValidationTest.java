package io.github.cwowhappy.familyfinance.family.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.family.application.InvitationService;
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
 * 邀请的两个写接口在边缘的参数校验（INV-I24 的边缘部分，见 test-cases/邀请.md 第 2.3、2.4 节）： 格式的问题由 Bean Validation 拦，
 * 明细码用约束的名字（接口设计 5.1 节）。 {@code code} 没有是 {@code NOT_BLANK}；{@code newProfile.name} 没有也是 {@code
 * NOT_BLANK}。 二选一的规则（{@code profileId} 和 {@code newProfile} 都没有或都带了）是条件必填，不在边缘拦， 由应用服务判（INV-I24 在
 * {@code InvitationEndpointsIntegrationTest} 对着真实的端点验）。
 *
 * <p>{@link InvitationService} 用 Mockito 替身——校验失败在进应用服务之前，业务一概走不到。 用独立环境的 MockMvc（不连数据库、不起整个服务）， 挂上
 * {@link GlobalExceptionHandler}； 独立环境里没有安全过滤链，所以 401、限流、跨站这些不在这里（限流在 {@code RateLimitFilter}，
 * 集成测试里验）。
 */
class InvitationControllerValidationTest {

  private static final String PATH_CHECK = "/api/v1/invitations/check";

  private static final String PATH_ACCEPT = "/api/v1/invitations/accept";

  private final InvitationService invitationService = mock(InvitationService.class);

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new InvitationController(invitationService))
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

  /** INV-I24 的边缘行：每行只违反一条校验，断言明细里对应的字段和约束名（级联的明细带属性路径，如 {@code newProfile.name}）。 */
  static Stream<Arguments> invalidBodies() {
    return Stream.of(
        Arguments.of(PATH_CHECK, "{}", "code", "NOT_BLANK"),
        Arguments.of(PATH_CHECK, "{\"code\":\"   \"}", "code", "NOT_BLANK"),
        Arguments.of(
            PATH_ACCEPT,
            "{\"profileId\":\"00000000-0000-0000-0000-000000000000\"}",
            "code",
            "NOT_BLANK"),
        Arguments.of(
            PATH_ACCEPT,
            "{\"code\":\"ABCDEFGH\",\"newProfile\":{}}",
            "newProfile.name",
            "NOT_BLANK"),
        Arguments.of(
            PATH_ACCEPT,
            "{\"code\":\"ABCDEFGH\",\"newProfile\":{\"name\":\"\"}}",
            "newProfile.name",
            "NOT_BLANK"));
  }

  @ParameterizedTest(name = "{0} 的正文 {1}：字段 {2} 的约束 {3}")
  @MethodSource("invalidBodies")
  @DisplayName("code 没有、只有空白，newProfile 的 name 没有或空：422 VALIDATION_FAILED，明细写明字段和约束名（INV-I24 的边缘）")
  void invalidBodiesAreValidationFailedWithConstraintDetail(
      String path, String body, String field, String code) throws Exception {
    mockMvc
        .perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：check、accept 一概没被调到
    verify(invitationService, never()).check(any(), any());
    verify(invitationService, never()).accept(any(), any(), any());
  }

  @Test
  @DisplayName("二选一的规则不在边缘拦：正文带 code 的请求能过边缘、进应用服务（profileId/REQUIRED 那一格在集成测试里对真实端点验）")
  void eitherChoiceIsJudgedByApplicationService() throws Exception {
    // 替身不会给出 REQUIRED 的明细（业务在应用服务里），这里只钉“边缘放行”；明细的断言在 InvitationEndpointsIntegrationTest
    mockMvc
        .perform(
            post(PATH_ACCEPT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"ABCDEFGH\"}"))
        .andExpect(status().isOk());

    verify(invitationService).accept(any(), any(), any());
  }
}
