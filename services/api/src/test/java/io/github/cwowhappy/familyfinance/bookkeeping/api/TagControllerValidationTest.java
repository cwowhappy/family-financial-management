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

import io.github.cwowhappy.familyfinance.bookkeeping.application.TagService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagResponse;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUserArgumentResolver;
import io.github.cwowhappy.familyfinance.shared.api.GlobalExceptionHandler;
import java.time.Instant;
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
 * 标签的写接口在边缘的参数校验（TAG-I06，见 test-cases/分类与标签.md 第 2.9 节）： 格式的问题由 Bean Validation 拦，明细码用约束的名字（接口设计
 * 5.1 节）。 新建和改名两个请求对象的约束一样，表驱动的三行各跑一遍。 {@link TagService} 用 Mockito 替身——校验失败在进应用服务之前，业务一概走不到。
 *
 * <p>用独立环境的 MockMvc（不连数据库、不起整个服务），挂上 {@link GlobalExceptionHandler}； 独立环境里没有安全过滤链，所以
 * 401、跨站这些不在这里（在集成测试里）。
 */
class TagControllerValidationTest {

  private static final String PATH = "/api/v1/ledgers/{ledgerId}/tags";

  private final TagService tagService = mock(TagService.class);

  private MockMvc mockMvc;

  private UUID ledgerId;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new TagController(tagService))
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

  /** TAG-I06 的表驱动：每行只违反一条校验，断言明细里对应的字段和约束名。 */
  static Stream<Arguments> invalidTagBodies() {
    String twentyOneChars = "字".repeat(21);
    return Stream.of(
        Arguments.of("{\"name\":\"\"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"   \"}", "name", "NOT_BLANK"),
        Arguments.of("{\"name\":\"" + twentyOneChars + "\"}", "name", "SIZE"));
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidTagBodies")
  @DisplayName("新建标签的名称空、只有空白、21 个字：422 VALIDATION_FAILED，明细写明字段和约束名（TAG-I06）")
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
    verify(tagService, never()).create(any(), any(), any());
  }

  @Test
  @DisplayName("新建的名称恰好 20 个字：过了上限的边界，请求走到应用服务（TAG-I06 的边界）")
  void createWithNameOfExactlyTwentyCharactersReachesTheService() throws Exception {
    TagResponse created =
        new TagResponse(UUID.randomUUID(), "签".repeat(20), Instant.now(), Instant.now());
    when(tagService.create(any(), any(), any())).thenReturn(created);

    mockMvc
        .perform(
            post(PATH, ledgerId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + "签".repeat(20) + "\"}"))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.name").value("签".repeat(20)));

    verify(tagService).create(any(), any(), any());
  }

  @ParameterizedTest(name = "字段 {1} 的约束 {2}")
  @MethodSource("invalidTagBodies")
  @DisplayName("改名的名称空、只有空白、21 个字：422 VALIDATION_FAILED，明细写明字段和约束名（TAG-I06）")
  void invalidRenameBodyIsValidationFailedWithConstraintDetail(
      String body, String field, String code) throws Exception {
    mockMvc
        .perform(
            put(PATH + "/{tagId}", ledgerId, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.details.length()").value(1))
        .andExpect(jsonPath("$.details[0].field").value(field))
        .andExpect(jsonPath("$.details[0].code").value(code));
    // 校验失败在进应用服务之前：改名一概没被调到
    verify(tagService, never()).rename(any(), any(), any(), any());
  }

  @Test
  @DisplayName("改名的名称恰好 20 个字：过了上限的边界，请求走到应用服务（TAG-I06 的边界）")
  void renameWithNameOfExactlyTwentyCharactersReachesTheService() throws Exception {
    TagResponse renamed =
        new TagResponse(UUID.randomUUID(), "签".repeat(20), Instant.now(), Instant.now());
    when(tagService.rename(any(), any(), any(), any())).thenReturn(renamed);

    mockMvc
        .perform(
            put(PATH + "/{tagId}", ledgerId, UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + "签".repeat(20) + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("签".repeat(20)));

    verify(tagService).rename(any(), any(), any(), any());
  }
}
