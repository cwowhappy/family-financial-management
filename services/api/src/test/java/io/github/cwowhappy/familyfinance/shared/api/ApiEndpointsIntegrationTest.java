package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.ObjectMapper;

/**
 * 接口的集成测试：把服务真正启动起来，验证公开的路径、默认拒绝、错误的统一格式（接口设计第 5 章、安全设计 4.2 节）。
 *
 * <p>“放行之后”的用例由 {@link TestEndpointsSecurity} 放行的测试接口来验证（它只放行 {@code TestControllers} 自己的五个路径；主代码里
 * {@code /api/v1/test/} 开头的接口照主过滤链处理，要登录）。
 */
@IntegrationTest
class ApiEndpointsIntegrationTest extends AbstractIntegrationTest {

  private static final String REQUEST_ID = "01234567-89ab-7cde-8f01-23456789abcd";

  @Value("${local.server.port}")
  private int port;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private TestAccounts testAccounts;

  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  @DisplayName("健康检查是公开的：返回 ok 和版本号")
  void healthIsPublic() throws Exception {
    HttpResponse<String> response = get("/api/v1/health");
    assertThat(response.statusCode()).isEqualTo(200);
    HealthResponse body = objectMapper.readValue(response.body(), HealthResponse.class);
    assertThat(body.status()).isEqualTo("ok");
    assertThat(body.service()).isEqualTo("api");
    assertThat(body.version()).isEqualTo("0.0.1");
  }

  @Test
  @DisplayName("容器内部的健康检查是公开的")
  void actuatorHealthIsPublic() throws Exception {
    HttpResponse<String> response = get("/actuator/health/readiness");
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("\"status\":\"UP\"");
  }

  @Test
  @DisplayName("没有登录：返回 401 和统一的错误格式，不带任何数据")
  void unauthenticatedRequestsGet401() throws Exception {
    HttpResponse<String> response = get("/api/v1/ledgers/" + UUID.randomUUID() + "/transactions");
    assertThat(response.statusCode()).isEqualTo(401);
    assertError(response, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("接口文档在 test 配置下要登录才能看")
  void apiDocsAreNotPublic() throws Exception {
    assertError(get("/v3/api-docs"), 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("地址不存在：404")
  void unknownPathGets404() throws Exception {
    // TestEndpointsSecurity 只放行测试夹具的五个路径（主代码里 /api/v1/test/ 开头的接口照主过滤链处理），
    // 未登录的未知地址先被认证拦下；带着会话才能走到分发器、落 404
    TestRequests requests = new TestRequests(port, objectMapper);
    TestAccounts.TestAccount account = testAccounts.create("api" + TestNames.randomSuffix());
    assertError(
        requests.getWithCookie("/api/v1/test/no-such-path", account.token()), 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("请求带请求标识时，响应原样带回；错误的响应里也有它")
  void requestIdTravelsWithTheResponse() throws Exception {
    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(uri("/api/v1/test/no-such-path"))
                .header(RequestIdFilter.HEADER, REQUEST_ID)
                .GET()
                .build());
    assertThat(response.headers().firstValue(RequestIdFilter.HEADER)).contains(REQUEST_ID);
    ErrorResponse body = objectMapper.readValue(response.body(), ErrorResponse.class);
    assertThat(body.requestId()).isEqualTo(REQUEST_ID);
  }

  @Test
  @DisplayName("不带请求标识时服务端自己生成一个")
  void requestIdIsGeneratedWhenAbsent() throws Exception {
    HttpResponse<String> response = get("/api/v1/health");
    assertThat(response.headers().firstValue(RequestIdFilter.HEADER))
        .hasValueSatisfying(generated -> assertThat(generated).matches("[0-9a-f]{32}"));
  }

  @Test
  @DisplayName("请求带来的请求标识不安全时不采信")
  void unsafeRequestIdIsNotTrusted() throws Exception {
    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(uri("/api/v1/health"))
                .header(RequestIdFilter.HEADER, "bad id")
                .GET()
                .build());
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue(RequestIdFilter.HEADER))
        .hasValueSatisfying(generated -> assertThat(generated).matches("[0-9a-f]{32}"));
  }

  @Test
  @DisplayName("放行的接口能正常访问")
  void testEndpointWorks() throws Exception {
    HttpResponse<String> response =
        post("/api/v1/test/echo", "{\"name\":\"示例\",\"amount\":\"12.50\"}", "application/json");
    assertThat(response.statusCode()).isEqualTo(200);
    // 小数输出成字符串，见下一个用例
    assertThat(response.body()).contains("\"name\":\"示例\"").contains("\"amount\":\"12.50\"");
  }

  @Test
  @DisplayName("小数在 JSON 里是十进制的字符串，不用数字（接口设计 2.2 节）")
  void decimalsAreSerializedAsText() throws Exception {
    // 输入是字符串或者数字都接受；输出一律是字符串，保留小数的位数
    HttpResponse<String> fromText =
        post("/api/v1/test/echo", "{\"name\":\"示例\",\"amount\":\"1234.56\"}", "application/json");
    HttpResponse<String> fromNumber =
        post("/api/v1/test/echo", "{\"name\":\"示例\",\"amount\":1234.56}", "application/json");

    assertThat(fromText.statusCode()).isEqualTo(200);
    assertThat(fromText.body()).contains("\"amount\":\"1234.56\"");
    assertThat(fromNumber.statusCode()).isEqualTo(200);
    assertThat(fromNumber.body()).contains("\"amount\":\"1234.56\"");
  }

  @Test
  @DisplayName("请求体的字段校验不通过：422，带字段级的错误明细")
  void bodyValidationFails() throws Exception {
    HttpResponse<String> response =
        post("/api/v1/test/echo", "{\"name\":\"\",\"amount\":-1}", "application/json");
    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponse body = assertError(response, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactlyInAnyOrder(tuple("name", "NOT_BLANK"), tuple("amount", "POSITIVE"));
  }

  @Test
  @DisplayName("查询参数的校验不通过：422，明细里带参数名和约束的名字")
  void parameterValidationFails() throws Exception {
    HttpResponse<String> response = get("/api/v1/test/required?page=0");
    assertThat(response.statusCode()).isEqualTo(422);
    ErrorResponse body = assertError(response, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("page", "MIN"));
  }

  @Test
  @DisplayName("缺少必填的参数：422")
  void missingParameterFails() throws Exception {
    assertError(get("/api/v1/test/required"), 422, "VALIDATION_FAILED");
  }

  @Test
  @DisplayName("参数的格式不对：422")
  void malformedParameterFails() throws Exception {
    assertError(get("/api/v1/test/required?page=abc"), 422, "VALIDATION_FAILED");
  }

  @Test
  @DisplayName("请求体不是合法的 JSON：400")
  void malformedJsonGets400() throws Exception {
    assertError(post("/api/v1/test/echo", "{not json", "application/json"), 400, "BAD_REQUEST");
  }

  @Test
  @DisplayName("不支持的请求方法：405，并告诉调用方支持哪些方法")
  void wrongMethodGets405() throws Exception {
    HttpResponse<String> response =
        send(
            HttpRequest.newBuilder(uri("/api/v1/test/echo"))
                .method("DELETE", HttpRequest.BodyPublishers.noBody())
                .build());
    assertError(response, 405, "METHOD_NOT_ALLOWED");
    assertThat(response.headers().firstValue(HttpHeaders.ALLOW)).hasValue("POST");
  }

  @Test
  @DisplayName("不支持的内容类型：415")
  void unsupportedMediaTypeGets415() throws Exception {
    assertError(
        post("/api/v1/test/json-only", "plain text", "text/plain"), 415, "UNSUPPORTED_MEDIA_TYPE");
  }

  @Test
  @DisplayName("领域的规则不满足：422，错误码是“模块码加情形”")
  void domainRuleViolationGets422() throws Exception {
    HttpResponse<String> response = get("/api/v1/test/business-rule");
    assertThat(response.statusCode()).isEqualTo(422);
    assertError(response, "SMP_ITEM_ALREADY_ARCHIVED");
  }

  @Test
  @DisplayName("预料之外的异常：500，不外泄内部的细节")
  void unexpectedExceptionGets500() throws Exception {
    HttpResponse<String> response = get("/api/v1/test/boom");
    assertThat(response.statusCode()).isEqualTo(500);
    ErrorResponse body = assertError(response, "INTERNAL_ERROR");
    assertThat(body.message()).doesNotContain("测试用的");
    assertThat(response.body()).doesNotContain("IllegalStateException");
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  private HttpResponse<String> get(String path) throws Exception {
    return send(HttpRequest.newBuilder(uri(path)).GET().build());
  }

  private HttpResponse<String> post(String path, String body, String contentType) throws Exception {
    return send(
        HttpRequest.newBuilder(uri(path))
            .header(HttpHeaders.CONTENT_TYPE, contentType)
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build());
  }

  private HttpResponse<String> send(HttpRequest request) throws Exception {
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 断言这是一个统一的错误响应，返回解析后的内容。 */
  private ErrorResponse assertError(HttpResponse<String> response, int status, String code)
      throws Exception {
    assertThat(response.statusCode()).isEqualTo(status);
    return assertError(response, code);
  }

  private ErrorResponse assertError(HttpResponse<String> response, String code) throws Exception {
    assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE))
        .hasValueSatisfying(contentType -> assertThat(contentType).startsWith("application/json"));
    ErrorResponse body = objectMapper.readValue(response.body(), ErrorResponse.class);
    assertThat(body.code()).isEqualTo(code);
    assertThat(body.message()).isNotBlank();
    assertThat(body.details()).isNotNull();
    assertThat(body.requestId())
        .isEqualTo(response.headers().firstValue(RequestIdFilter.HEADER).orElse(null));
    return body;
  }
}
