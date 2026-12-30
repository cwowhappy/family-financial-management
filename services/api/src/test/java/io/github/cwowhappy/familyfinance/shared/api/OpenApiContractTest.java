package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.api.TestSmsController;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * OpenAPI 的契约（决策 09）：接口服务生成的文档要和纳入版本管理的 {@code services/api/openapi.json} 一致。 用例是 API-C01 到
 * API-C02，见 test-cases/账号安全.md。
 *
 * <p>文档在 test 配置下要登录才能看，带 {@link TestAccounts} 的会话取。重新导出用 {@code ./gradlew exportOpenApi}： 带系统属性
 * {@code app.openapi.export=true} 跑同一个测试，写文件而不是比对。
 */
@IntegrationTest
class OpenApiContractTest extends AbstractIntegrationTest {

  /** 文档的地址：test 配置下要登录。 */
  private static final String DOCS_PATH = "/v3/api-docs";

  /** 文档里 {@code info.title} 的值（OpenApiConfig 里设置的），改动它来模拟文档漂移。 */
  private static final String TITLE = "家庭财务管理系统的接口";

  /** OpenAPI 的方法键：路径条目里只有这些键才是操作。 */
  private static final List<String> METHODS = List.of("get", "post", "put", "delete", "patch");

  /**
   * F-001 的 10 个接口、F-002 资金账户的 6 个、交易的 5 个、分类和默认值的 2 个， F-003 分类的 6 个写接口（列表的 GET 已在上面，只加了参数和字段）、
   * 标签的 4 个， F-004 家庭的 10 个（创建、当前、修改、成员列表、移除、退出、转让管理员、解散、生成邀请、查看有效邀请；设计 2.1 节）、 成员档案的 6 个（设计 2.3
   * 节）、 邀请的 2 个（校验、接受；设计 2.2 节）， F-005 账本设置的 1 个（设计 2.2 节）、币种清单的 1 个（设计 2.1 节）、汇率查询的 1 个（设计 2.3 节），
   * F-006 测试取码的 1 个（设计 2.4 节）、绑定与解绑手机号的 3 个（设计 2.2 节）、微信的发起授权、解绑和回调的 3 个（设计 2.2 节）、 找回密码的 2 个（设计
   * 2.1 节）：路径和 OpenAPI 的方法键。
   */
  private static final List<Endpoint> FEATURE_ENDPOINTS =
      List.of(
          new Endpoint("/api/v1/ledgers/{ledgerId}/settings", "put"),
          new Endpoint("/api/v1/currencies", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/exchange-rates", "get"),
          new Endpoint("/api/v1/auth/register", "post"),
          new Endpoint("/api/v1/auth/login", "post"),
          new Endpoint("/api/v1/auth/logout", "post"),
          new Endpoint("/api/v1/users/me", "get"),
          new Endpoint("/api/v1/users/me/password", "put"),
          new Endpoint("/api/v1/auth/sessions", "get"),
          new Endpoint("/api/v1/auth/sessions/{sessionId}", "delete"),
          new Endpoint("/api/v1/ledgers", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}", "get"),
          new Endpoint("/api/v1/users/me/current-ledger", "put"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/accounts", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/accounts", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/accounts/{accountId}", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/accounts/{accountId}", "put"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/accounts/{accountId}/archive", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/accounts/{accountId}/unarchive", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/transactions", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/transactions", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/transactions/{transactionId}", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/transactions/{transactionId}", "put"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/transactions/{transactionId}", "delete"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/transaction-defaults", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories/{categoryId}", "put"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories/{categoryId}", "delete"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories/{categoryId}/hide", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories/{categoryId}/unhide", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/categories/{categoryId}/merge", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/tags", "get"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/tags", "post"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/tags/{tagId}", "put"),
          new Endpoint("/api/v1/ledgers/{ledgerId}/tags/{tagId}", "delete"),
          new Endpoint("/api/v1/families", "post"),
          new Endpoint("/api/v1/families/current", "get"),
          new Endpoint("/api/v1/families/current", "put"),
          new Endpoint("/api/v1/families/current/memberships", "get"),
          new Endpoint("/api/v1/families/current/memberships/{membershipId}", "delete"),
          new Endpoint("/api/v1/families/current/memberships/me", "delete"),
          new Endpoint("/api/v1/families/current/admin", "put"),
          new Endpoint("/api/v1/families/current/dissolve", "post"),
          new Endpoint("/api/v1/families/current/member-profiles", "get"),
          new Endpoint("/api/v1/families/current/member-profiles", "post"),
          new Endpoint("/api/v1/families/current/member-profiles/{profileId}", "put"),
          new Endpoint("/api/v1/families/current/member-profiles/{profileId}", "delete"),
          new Endpoint("/api/v1/families/current/member-profiles/{profileId}/archive", "post"),
          new Endpoint("/api/v1/families/current/member-profiles/{profileId}/unarchive", "post"),
          new Endpoint("/api/v1/families/current/invitations", "post"),
          new Endpoint("/api/v1/families/current/invitations/active", "get"),
          new Endpoint("/api/v1/invitations/check", "post"),
          new Endpoint("/api/v1/invitations/accept", "post"),
          new Endpoint(TestSmsController.PATH, "get"),
          new Endpoint("/api/v1/users/me/phone/code", "post"),
          new Endpoint("/api/v1/users/me/phone", "post"),
          new Endpoint("/api/v1/users/me/phone/unbind", "post"),
          new Endpoint("/api/v1/users/me/wechat/authorizations", "post"),
          new Endpoint("/api/v1/users/me/wechat/unbind", "post"),
          new Endpoint("/api/v1/auth/wechat/callback", "get"),
          new Endpoint("/api/v1/auth/password-reset/code", "post"),
          new Endpoint("/api/v1/auth/password-reset", "post"));

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  private TestRequests requests;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
  }

  @Test
  @DisplayName("导出的文件和接口服务生成的文档一致（API-C01）；带导出属性时改成写文件")
  void exportedFileMatchesGeneratedDocs() throws Exception {
    String generated = fetchDocs();
    if (Boolean.getBoolean("app.openapi.export")) {
      OpenApiFile.write(generated);
      return;
    }
    Optional<String> difference =
        OpenApiFile.firstDifference(OpenApiFile.read(), OpenApiFile.sorted(generated));
    assertThat(difference).as(OpenApiFile.DRIFT_HINT, difference.orElse("")).isEmpty();
  }

  @Test
  @DisplayName("文档改了一处时能报出不同，说明里有重新导出的命令（API-C02）")
  void detectsDrift() throws Exception {
    String generated = OpenApiFile.sorted(fetchDocs());
    String drifted = generated.replace(TITLE, "别的系统的接口");

    Optional<String> difference = OpenApiFile.firstDifference(generated, drifted);

    assertThat(difference).isPresent();
    assertThat(String.format(OpenApiFile.DRIFT_HINT, difference.orElse("")))
        .contains("./gradlew exportOpenApi");
  }

  @Test
  @DisplayName("文档里有这个 feature 的 63 个接口，路径和方法都在（API-C01）")
  void documentsFeatureEndpoints() throws Exception {
    Map<String, Object> docs = objectMapper.readValue(fetchDocs(), new TypeReference<>() {});
    @SuppressWarnings("unchecked")
    Map<String, Object> paths = (Map<String, Object>) docs.get("paths");

    assertThat(paths).isNotNull();
    for (Endpoint endpoint : FEATURE_ENDPOINTS) {
      assertThat(paths).containsKey(endpoint.path());
      @SuppressWarnings("unchecked")
      Map<String, Object> item = (Map<String, Object>) paths.get(endpoint.path());
      assertThat(item).containsKey(endpoint.method());
    }
    // 只在测试里用的接口（TestControllers）不能混进文档：契约文件是对外的接口清单，
    // 前端要用它生成类型，带着生产环境里没有的接口就会生成出用不了的类型。
    // 精确豁免测试取码这一条（设计 2.4 节）：它是主代码里真实的接口、替身装配时存在，契约里要有它；
    // TestControllers 的 @Hidden 挡其余的 /api/v1/test/ 路径照旧有效。
    // test 配置显式改成 aliyun 时这条断言会失败——那是有意的提醒，不是缺陷
    assertThat(paths.keySet())
        .noneMatch(
            path -> path.startsWith("/api/v1/test/") && !path.equals(TestSmsController.PATH));
    // 当前用户由参数解析器从会话里取，不通过查询串传入：没有任何操作带名为 current 的查询参数，
    // 防止它再被 springdoc 扫进文档（OpenApiConfig 里按类型忽略）
    for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> item = (Map<String, Object>) pathEntry.getValue();
      for (String method : METHODS) {
        if (!(item.get(method) instanceof Map)) {
          continue;
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> parameters =
            (List<Map<String, Object>>) ((Map<?, ?>) item.get(method)).get("parameters");
        assertThat(parameters == null ? List.of() : parameters)
            .as("路径 %s 的 %s 不该带名为 current 的查询参数", pathEntry.getKey(), method)
            .extracting(parameter -> parameter.get("name"))
            .doesNotContain("current");
      }
    }
    // 响应的每个属性都必须在 required 里：字段实际一定出现，不标的话前端生成的类型全是可选的
    // （SessionResponse 的 ipAddress 和 userAgent 键必填、值可空，见 SessionResponse 的注解；
    // ErrorDetail 是领域层的 record、不挂接口文档的注解，required 由 OpenApiConfig 的定制器写）
    @SuppressWarnings("unchecked")
    Map<String, Object> schemas =
        (Map<String, Object>)
            ((Map<String, Object>) docs.getOrDefault("components", Map.of()))
                .getOrDefault("schemas", Map.of());
    for (Map.Entry<String, Object> schemaEntry : schemas.entrySet()) {
      boolean covered =
          schemaEntry.getKey().endsWith("Response") || schemaEntry.getKey().equals("ErrorDetail");
      if (!covered || !(schemaEntry.getValue() instanceof Map)) {
        continue;
      }
      @SuppressWarnings("unchecked")
      Map<String, Object> schema = (Map<String, Object>) schemaEntry.getValue();
      if (!(schema.get("properties") instanceof Map)) {
        continue;
      }
      @SuppressWarnings("unchecked")
      Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
      @SuppressWarnings("unchecked")
      List<String> required = (List<String>) schema.getOrDefault("required", List.of());
      assertThat(required)
          .as("schema %s 的每个属性都该在 required 里", schemaEntry.getKey())
          .containsExactlyInAnyOrderElementsOf(properties.keySet());
    }
  }

  @Test
  @DisplayName("响应内容的媒体类型统一声明 application/json，没有 */*（F-002 遗留 12）")
  void responseContentMediaTypesAreJson() throws Exception {
    Map<String, Object> docs = objectMapper.readValue(fetchDocs(), new TypeReference<>() {});
    @SuppressWarnings("unchecked")
    Map<String, Object> paths = (Map<String, Object>) docs.get("paths");

    List<String> unexpectedMediaTypes = new ArrayList<>();
    for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> item = (Map<String, Object>) pathEntry.getValue();
      for (String method : METHODS) {
        if (!(item.get(method) instanceof Map)) {
          continue;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> responses =
            (Map<String, Object>) ((Map<?, ?>) item.get(method)).get("responses");
        if (responses == null) {
          continue;
        }
        for (Map.Entry<String, Object> responseEntry : responses.entrySet()) {
          @SuppressWarnings("unchecked")
          Map<String, Object> content =
              (Map<String, Object>) ((Map<?, ?>) responseEntry.getValue()).get("content");
          if (content == null) {
            continue;
          }
          for (String mediaType : content.keySet()) {
            if (!mediaType.equals("application/json")) {
              unexpectedMediaTypes.add(
                  pathEntry.getKey()
                      + " "
                      + method
                      + " "
                      + responseEntry.getKey()
                      + ": "
                      + mediaType);
            }
          }
        }
      }
    }
    assertThat(unexpectedMediaTypes)
        .as(
            "springdoc 对没标 content 的响应生成 */*；接口全收发 JSON，要统一声明 application/json（F-002 遗留 12，OpenApiConfig 里统一改）")
        .isEmpty();
  }

  @Test
  @DisplayName("每个操作都声明了至少一个 2xx 的成功响应，微信回调例外（它只有 302）")
  void everyOperationDeclaresASuccessResponse() throws Exception {
    Map<String, Object> docs = objectMapper.readValue(fetchDocs(), new TypeReference<>() {});
    @SuppressWarnings("unchecked")
    Map<String, Object> paths = (Map<String, Object>) docs.get("paths");

    // springdoc 一旦见到 @ApiResponses 就不再输出推断的 200：漏写显式的 2xx 声明，
    // 成功的契约就从文档里消失（Task 6 修复轮修掉的回归，这里钉住）
    List<String> missing = new ArrayList<>();
    for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
      if (AccountSecurityController.PATH_WECHAT_CALLBACK.equals(pathEntry.getKey())) {
        continue; // 回调只有 302：失败也是重定向，不落成 JSON（设计 2.2 节）
      }
      @SuppressWarnings("unchecked")
      Map<String, Object> item = (Map<String, Object>) pathEntry.getValue();
      for (String method : METHODS) {
        if (!(item.get(method) instanceof Map)) {
          continue;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> responses =
            (Map<String, Object>) ((Map<?, ?>) item.get(method)).get("responses");
        boolean hasSuccess =
            (responses == null ? Map.<String, Object>of() : responses)
                .keySet().stream().anyMatch(code -> code.length() == 3 && code.charAt(0) == '2');
        if (!hasSuccess) {
          missing.add(pathEntry.getKey() + " " + method);
        }
      }
    }
    assertThat(missing).as("这些操作没有 2xx 的成功响应").isEmpty();
  }

  @Test
  @DisplayName("422 和 429 的响应内容都引用 ErrorResponse 的 schema")
  void errorResponsesReferenceErrorResponseSchema() throws Exception {
    Map<String, Object> docs = objectMapper.readValue(fetchDocs(), new TypeReference<>() {});
    @SuppressWarnings("unchecked")
    Map<String, Object> paths = (Map<String, Object>) docs.get("paths");

    // 422/429 的正文都是统一的错误 JSON（RestApiErrorWriter 写出）：声明里引用了别的 schema
    // 说明成功响应的声明写错了位置（Task 6 修复轮修掉的回归，这里钉住）
    List<String> violations = new ArrayList<>();
    for (Map.Entry<String, Object> pathEntry : paths.entrySet()) {
      @SuppressWarnings("unchecked")
      Map<String, Object> item = (Map<String, Object>) pathEntry.getValue();
      for (String method : METHODS) {
        if (!(item.get(method) instanceof Map)) {
          continue;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> responses =
            (Map<String, Object>) ((Map<?, ?>) item.get(method)).get("responses");
        if (responses == null) {
          continue;
        }
        for (String code : List.of("422", "429")) {
          Object response = responses.get(code);
          if (response == null) {
            continue; // 这条接口没有声明这个状态码（有的接口不设 422 或 429）
          }
          @SuppressWarnings("unchecked")
          Map<String, Object> content = (Map<String, Object>) ((Map<?, ?>) response).get("content");
          if (content == null) {
            violations.add(pathEntry.getKey() + " " + method + " " + code + " 没有 content");
            continue;
          }
          @SuppressWarnings("unchecked")
          Map<String, Object> json = (Map<String, Object>) content.get("application/json");
          String ref =
              json != null && json.get("schema") instanceof Map
                  ? String.valueOf(((Map<?, ?>) json.get("schema")).get("$ref"))
                  : null;
          if (!"#/components/schemas/ErrorResponse".equals(ref)) {
            violations.add(pathEntry.getKey() + " " + method + " " + code + " 引用的是 " + ref);
          }
        }
      }
    }
    assertThat(violations).as("这些 422/429 声明没有引用 ErrorResponse").isEmpty();
  }

  @Test
  @DisplayName("文档里可空的对象引用写成 anyOf 两支，且没有 $ref 和 type null 并存的属性（FAM-I46）")
  void nullableObjectRefsUseAnyOf() throws Exception {
    Map<String, Object> docs = objectMapper.readValue(fetchDocs(), new TypeReference<>() {});
    // 整份文档（components 的全部 schema、路径里内联的参数和请求/响应对象都在内）里，
    // 不允许再有 $ref 和 type null 并存的节点：那是交集语义、生成前端类型的工具也不认（Task 12a）
    List<String> violations = new ArrayList<>();
    collectNullableRefViolations(docs, "$", violations);
    assertThat(violations).as("这些位置仍有 $ref 和 type null 并存，文档里要写成 anyOf 两支").isEmpty();

    @SuppressWarnings("unchecked")
    Map<String, Object> schemas =
        (Map<String, Object>)
            ((Map<String, Object>) docs.getOrDefault("components", Map.of()))
                .getOrDefault("schemas", Map.of());
    assertNullableRefAsAnyOf(schemas, "MembershipResponse", "profile", "MembershipProfileResponse");
    assertNullableRefAsAnyOf(
        schemas, "MemberProfileResponse", "member", "MemberProfileMemberResponse");
  }

  /** 递归收集「同一路径的属性既有 {@code $ref} 又声明了 null 类型」的节点（整棵 JSON 树都走）。 */
  private static void collectNullableRefViolations(
      Object node, String path, List<String> violations) {
    if (node instanceof Map<?, ?> map) {
      if (map.containsKey("$ref") && declaresNull(map.get("type"))) {
        violations.add(path);
      }
      for (Map.Entry<?, ?> entry : map.entrySet()) {
        collectNullableRefViolations(
            entry.getValue(), child(path, String.valueOf(entry.getKey())), violations);
      }
      return;
    }
    if (node instanceof List<?> items) {
      for (int i = 0; i < items.size(); i++) {
        collectNullableRefViolations(items.get(i), path + "[" + i + "]", violations);
      }
    }
  }

  /** type 声明了 null：要么是字符串 {@code "null"}，要么是含 {@code "null"} 的数组。 */
  private static boolean declaresNull(Object type) {
    if ("null".equals(type)) {
      return true;
    }
    return type instanceof List<?> types && types.contains("null");
  }

  private static String child(String path, String key) {
    return path + "." + key;
  }

  /** 断言一个可空的对象引用属性是 anyOf 两支：一支 $ref 指向目标 schema、一支 type 是 null。 */
  private static void assertNullableRefAsAnyOf(
      Map<String, Object> schemas, String schemaName, String propertyName, String refTarget) {
    @SuppressWarnings("unchecked")
    Map<String, Object> property =
        (Map<String, Object>)
            ((Map<String, Object>)
                    ((Map<String, Object>) schemas.get(schemaName)).get("properties"))
                .get(propertyName);
    assertThat(property).as("%s.%s", schemaName, propertyName).isNotNull();
    assertThat(property)
        .as("%s.%s 本节点上不该再有 $ref", schemaName, propertyName)
        .doesNotContainKeys("$ref");
    assertThat(property)
        .as("%s.%s 本节点上不该再有 type", schemaName, propertyName)
        .doesNotContainKeys("type");
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> anyOf = (List<Map<String, Object>>) property.get("anyOf");
    assertThat(anyOf).as("%s.%s 是 anyOf 两支", schemaName, propertyName).hasSize(2);
    // 两支各自只有一个键：一支只有 $ref（指向目标 schema），一支只有 type 是 null
    assertThat(anyOf.get(0))
        .as("%s.%s 的 $ref 一支", schemaName, propertyName)
        .hasSize(1)
        .containsEntry("$ref", "#/components/schemas/" + refTarget);
    assertThat(anyOf.get(1))
        .as("%s.%s 的 null 一支", schemaName, propertyName)
        .hasSize(1)
        .containsEntry("type", "null");
  }

  /** 带一个不必先改密码的会话取文档，返回响应的 JSON。 */
  private String fetchDocs() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("api" + TestNames.randomSuffix());
    HttpResponse<String> response = requests.getWithCookie(DOCS_PATH, account.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return response.body();
  }

  /** 一个接口的位置：路径加方法。 */
  private record Endpoint(String path, String method) {}
}
