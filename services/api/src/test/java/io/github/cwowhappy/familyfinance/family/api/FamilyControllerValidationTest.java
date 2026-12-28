package io.github.cwowhappy.familyfinance.family.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.family.application.FamilyService;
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
 * 家庭的写接口在边缘的参数校验（FAM-I07、I08、I19，见 test-cases/家庭.md 第 3.1、3.3 节）： 格式的问题由 Bean Validation
 * 拦，明细码用约束的名字（接口设计 5.1 节）。 创建和修改两个请求对象的约束一样，表驱动各跑一遍；头像的长度（65 个字符）也在这里。
 *
 * <p>边缘拦不到的行（名称只有 1 个字——{@code Size(max = 20)} 拦的是上限，下限在聚合里）在集成测试里对着真实的端点验。 {@link FamilyService} 用
 * Mockito 替身——校验失败在进应用服务之前，业务一概走不到。 用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler}；
 * 独立环境里没有安全过滤链，所以 401、跨站这些不在这里（在集成测试里）。
 */
class FamilyControllerValidationTest {

  private static final String PATH_FAMILIES = "/api/v1/families";

  private static final String PATH_CURRENT = "/api/v1/families/current";

  private final FamilyService familyService = mock(FamilyService.class);

  private final InvitationService invitationService = mock(InvitationService.class);

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new FamilyController(familyService, invitationService))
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

  /** FAM-I07、I19 的表驱动：每行只违反一条校验，断言明细里对应的字段和约束名。 */
  static Stream<Arguments> invalidFamilyBodies() {
    String twentyOneChars = "字".repeat(21);
    return Stream.of(
        Arguments.of("{\"avatar\":\"home\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"   \"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"" + twentyOneChars + "\"}", "name", "SIZE"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidFamilyBodies")
  @DisplayName("创建家庭的名称没有、空、只有空白、21 个字：422 VALIDATION_FAILED，明细写明字段和约束名（FAM-I07）")
  void invalidCreateBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(post(PATH_FAMILIES).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：创建一概没被调到
    verify(familyService, never()).create(any(), any());
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidFamilyBodies")
  @DisplayName("修改家庭的名称没有、空、只有空白、21 个字：422 VALIDATION_FAILED，明细写明字段和约束名（FAM-I19）")
  void invalidUpdateBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(put(PATH_CURRENT).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：修改一概没被调到
    verify(familyService, never()).update(any(), any());
  }

  @Test
  @DisplayName("创建家庭带 65 个字符的头像：422 VALIDATION_FAILED，明细 avatar、SIZE（FAM-I08）")
  void createWithAvatarOfSixtyFiveCharactersIsRejected() throws Exception {
    String body = "{\"name\":\"张家\",\"avatar\":\"" + "a".repeat(65) + "\"}";

    mockMvc
        .perform(post(PATH_FAMILIES).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("avatar"))
        .andExpect(jsonPath("$.details[0].code").value("SIZE"));

    verify(familyService, never()).create(any(), any());
  }
}
