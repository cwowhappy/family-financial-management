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

import io.github.cwowhappy.familyfinance.family.application.MemberProfileService;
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
 * 成员档案的新增和修改接口在边缘的参数校验（PROF-I06 里边缘拦得下的几行，见 test-cases/成员档案.md 第 1.2、1.3 节）： 格式的问题由 Bean Validation
 * 拦，明细码用约束的名字（接口设计 5.1 节）。 新增和修改共用一个请求对象，表驱动各跑一遍；{@code relationship} 的值解析不了是 400 {@code
 * BAD_REQUEST} （Jackson 解析枚举失败，照 F-002 用例 TXN-I31 的先例）。
 *
 * <p>边缘拦不到的行（出生日期晚于今天——{@code AFTER_TODAY} 在聚合里判）在 {@code MemberProfileEndpointsIntegrationTest}
 * 里对着真实的端点验。 {@link MemberProfileService} 用 Mockito 替身——校验失败在进应用服务之前，业务一概走不到。 用独立环境的
 * MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler}； 独立环境里没有安全过滤链，所以 401、跨站这些不在这里（在集成测试里）。
 */
class MemberProfileControllerValidationTest {

  private static final String PATH_MEMBER_PROFILES = "/api/v1/families/current/member-profiles";

  private final MemberProfileService memberProfileService = mock(MemberProfileService.class);

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new MemberProfileController(memberProfileService))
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

  /** PROF-I06 的表驱动：每行只违反一条校验，断言明细里对应的字段和约束名。 */
  static Stream<Arguments> invalidProfileBodies() {
    String twentyOneChars = "字".repeat(21);
    return Stream.of(
        Arguments.of("{\"relationship\":\"CHILD\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"   \"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"" + twentyOneChars + "\"}", "name", "SIZE"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidProfileBodies")
  @DisplayName("新增档案的姓名没有、空、只有空白、21 个字：422 VALIDATION_FAILED，明细写明字段和约束名（PROF-I06）")
  void invalidCreateBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(post(PATH_MEMBER_PROFILES).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：新增一概没被调到
    verify(memberProfileService, never()).create(any(), any());
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidProfileBodies")
  @DisplayName("修改档案的姓名没有、空、只有空白、21 个字：422 VALIDATION_FAILED，明细写明字段和约束名（PROF-I06、PROF-I10）")
  void invalidUpdateBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(
            put(PATH_MEMBER_PROFILES + "/" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：修改一概没被调到
    verify(memberProfileService, never()).update(any(), any(), any());
  }

  @Test
  @DisplayName("新增档案的 relationship 是 COUSIN：400 BAD_REQUEST，枚举的值解析不了（PROF-I06）")
  void createWithUnknownRelationshipIsBadRequest() throws Exception {
    String body = "{\"name\":\"小张\",\"relationship\":\"COUSIN\"}";

    mockMvc
        .perform(post(PATH_MEMBER_PROFILES).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(400))
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

    verify(memberProfileService, never()).create(any(), any());
  }

  @Test
  @DisplayName("修改档案的 relationship 是 COUSIN：400 BAD_REQUEST，枚举的值解析不了（PROF-I06）")
  void updateWithUnknownRelationshipIsBadRequest() throws Exception {
    String body = "{\"name\":\"小张\",\"relationship\":\"COUSIN\"}";

    mockMvc
        .perform(
            put(PATH_MEMBER_PROFILES + "/" + UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(400))
        .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

    verify(memberProfileService, never()).update(any(), any(), any());
  }
}
