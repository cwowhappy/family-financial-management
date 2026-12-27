package io.github.cwowhappy.familyfinance.bookkeeping.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategoryService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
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
 * 分类的写接口在边缘的参数校验（CAT-I23、I24、I48、I94，见 test-cases/分类与标签.md 第 2 节）： 格式的问题由 Bean Validation 拦，
 * 明细码用约束的名字（接口设计 5.1 节）。 {@link CategoryService} 用 Mockito 替身——校验失败在进应用服务之前，业务一概走不到。
 *
 * <p>用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler}； 独立环境里没有安全过滤链，所以
 * 401、跨站这些不在这里（在集成测试里）。
 */
class CategoryControllerValidationTest {

  private static final String PATH = "/api/v1/ledgers/{ledgerId}/categories";

  private final CategoryService categoryService = mock(CategoryService.class);

  private MockMvc mockMvc;

  private UUID ledgerId;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new CategoryController(categoryService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
            .build();
    // 当前用户：独立环境里过滤器不跑，直接放进安全上下文（参数解析器从这里取）
    SecurityContextHolder.getContext()
        .setAuthentication(
            new UsernamePasswordAuthenticationToken(
                new CurrentUser(UUID.randomUUID(), UUID.randomUUID(), false), null));
    ledgerId = UUID.randomUUID();
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  /** CAT-I23 的表驱动：每行一次新建请求、只违反一条校验，断言明细里对应的字段和约束名。 */
  static Stream<Arguments> invalidCreateBodies() {
    String elevenChars = "字".repeat(11);
    String sixtyFiveChars = "a".repeat(65);
    return Stream.of(
        Arguments.of("{\"type\":\"EXPENSE\",\"name\":\"\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"type\":\"EXPENSE\",\"name\":\"   \"}", "name", "NOT_BLANK"),
        Arguments.of("{\"type\":\"EXPENSE\",\"name\":\"" + elevenChars + "\"}", "name", "SIZE"),
        Arguments.of(
            "{\"type\":\"EXPENSE\",\"name\":\"咖啡\",\"icon\":\"" + sixtyFiveChars + "\"}",
            "icon",
            "SIZE"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidCreateBodies")
  @DisplayName("新建的格式不对是 422 VALIDATION_FAILED，明细写明字段和约束名（CAT-I23）")
  void invalidCreateBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(post(PATH, ledgerId).contentType(MediaType.APPLICATION_JSON).content(body))
        .andExpect(status().is(422))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：新建一概没被调到
    verify(categoryService, never()).create(any(), any(), any());
  }

  @Test
  @DisplayName("新建的名称恰好 10 个字：过了上限的边界，请求走到应用服务（CAT-I23 的边界）")
  void createWithNameOfExactlyTenCharactersReachesTheService() throws Exception {
    CategoryResponse created =
        new CategoryResponse(
            UUID.randomUUID(),
            CategoryType.EXPENSE,
            null,
            "咖".repeat(10),
            null,
            false,
            false,
            1,
            CategoryStatus.ACTIVE,
            false);
    when(categoryService.create(any(), any(), any())).thenReturn(created);

    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"EXPENSE\",\"name\":\"" + "咖".repeat(10) + "\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.name").value("咖".repeat(10)));

    verify(categoryService).create(any(), any(), any());
  }

  @Test
  @DisplayName("缺 type 或缺 name：422 VALIDATION_FAILED，明细恰好一项 type/NOT_NULL、name/NOT_BLANK（CAT-I24）")
  void missingRequiredFieldsAreRejectedWithConstraintNames() throws Exception {
    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"咖啡\"}"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("type"))
        .andExpect(jsonPath("$.details[0].code").value("NOT_NULL"));

    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"type\":\"EXPENSE\"}"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("name"))
        .andExpect(jsonPath("$.details[0].code").value("NOT_BLANK"));
  }

  /** CAT-I48 的表驱动：编辑的名称空、超长，约束名和新建一致。 */
  static Stream<Arguments> invalidUpdateBodies() {
    String elevenChars = "字".repeat(11);
    return Stream.of(
        Arguments.of("{\"name\":\"\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"" + elevenChars + "\"}", "name", "SIZE"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidUpdateBodies")
  @DisplayName("编辑的名称空或超长是 422 VALIDATION_FAILED，明细写明字段和约束名（CAT-I48）")
  void invalidUpdateBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(
            put(PATH + "/{categoryId}", ledgerId, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：编辑一概没被调到
    verify(categoryService, never()).update(any(), any(), any(), any());
  }

  @Test
  @DisplayName("编辑的名称恰好 10 个字：过了上限的边界，请求走到应用服务（CAT-I48 的边界）")
  void updateWithNameOfExactlyTenCharactersReachesTheService() throws Exception {
    CategoryResponse updated =
        new CategoryResponse(
            UUID.randomUUID(),
            CategoryType.EXPENSE,
            null,
            "咖".repeat(10),
            null,
            false,
            false,
            1,
            CategoryStatus.ACTIVE,
            false);
    when(categoryService.update(any(), any(), any(), any())).thenReturn(updated);

    mockMvc
        .perform(
            put(PATH + "/{categoryId}", ledgerId, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + "咖".repeat(10) + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("咖".repeat(10)));

    verify(categoryService).update(any(), any(), any(), any());
  }

  @Test
  @DisplayName("合并缺 targetId：422 VALIDATION_FAILED，明细恰好一项 targetId/NOT_NULL（CAT-I94）")
  void mergeWithoutTargetIdIsRequired() throws Exception {
    mockMvc
        .perform(
            post(PATH + "/{categoryId}/merge", ledgerId, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value("targetId"))
        .andExpect(jsonPath("$.details[0].code").value("NOT_NULL"));
  }
}
