package io.github.cwowhappy.familyfinance.support;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 集成测试的请求、解析和断言辅助（{@link TestRequests} 也建在它上面）：带会话 Cookie 的 GET、POST、PUT、DELETE 发到 {@code
 * local.server.port}， 响应的解析，统一错误响应的断言。
 *
 * <p>{@code token} 是会话令牌：不为空时设成 {@code ffm_session} 的 Cookie，为空时不带（没有登录的用例）。 和 {@link TestAccounts}
 * 并列放在测试支撑里，新的集成测试都用它发请求、解析和断言，不再在测试类里各写一套。
 */
public final class IntegrationHttp {

  /** 给 {@link #json} 用的：正文里的值只有字符串和 UUID，和应用配置的 ObjectMapper 序列化结果一致。 */
  private static final ObjectMapper JSON = new ObjectMapper();

  private final HttpClient client;

  private final ObjectMapper objectMapper;

  private final int port;

  private IntegrationHttp(int port, ObjectMapper objectMapper) {
    this.client = HttpClient.newHttpClient();
    this.objectMapper = objectMapper;
    this.port = port;
  }

  /** 指向测试实例的服务端口建一个；objectMapper 用应用里注入的那个。 */
  public static IntegrationHttp create(int port, ObjectMapper objectMapper) {
    return new IntegrationHttp(port, objectMapper);
  }

  /** 请求的组装起点：指向测试实例的服务端口，请求头和正文由调用方接着设（自定义的请求用）。 */
  public HttpRequest.Builder builder(String path) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
  }

  /** 发一个组装好的请求。 */
  public HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个带会话 Cookie 的 GET 请求；token 为空时不带。 */
  public HttpResponse<String> get(String path, String token)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder = builder(path).GET();
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    return send(builder.build());
  }

  /** 发一个带会话 Cookie 的 JSON POST 请求，正文由 Map 序列化。 */
  public HttpResponse<String> postJson(String path, String token, Map<String, Object> body)
      throws IOException, InterruptedException {
    return postRaw(
        path,
        token,
        objectMapper.writeValueAsString(body),
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 发一个带会话 Cookie 的 JSON PUT 请求，正文由 Map 序列化。 */
  public HttpResponse<String> putJson(String path, String token, Map<String, Object> body)
      throws IOException, InterruptedException {
    return putRaw(
        path,
        token,
        objectMapper.writeValueAsString(body),
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 发一个带会话 Cookie 的 POST，正文原文、请求头由用例指定（记一笔带幂等键、跨站的用例用）；token 为空时不带 Cookie。 */
  public HttpResponse<String> postRaw(
      String path, String token, String body, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder = builder(path).POST(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(builder::header);
    return send(builder.build());
  }

  /** 发一个带会话 Cookie 的 PUT，正文原文、请求头由用例指定；token 为空时不带 Cookie。 */
  public HttpResponse<String> putRaw(
      String path, String token, String body, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder = builder(path).PUT(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(builder::header);
    return send(builder.build());
  }

  /** 发一个没有正文的 POST，请求头由用例指定（同源的检查对没有正文的请求放行）；token 为空时不带 Cookie。 */
  public HttpResponse<String> postNoBody(String path, String token, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder = builder(path).POST(HttpRequest.BodyPublishers.noBody());
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(builder::header);
    return send(builder.build());
  }

  /** 发一个带会话 Cookie 的 DELETE，没有正文，请求头由用例指定；token 为空时不带 Cookie。 */
  public HttpResponse<String> delete(String path, String token, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder builder = builder(path).DELETE();
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(builder::header);
    return send(builder.build());
  }

  /** 把响应的正文解析成给定的类型。 */
  public <T> T read(HttpResponse<String> response, Class<T> type) {
    return objectMapper.readValue(response.body(), type);
  }

  /** 断言这是一个统一的错误响应（状态码、Content-Type 是 JSON、错误码、说明、明细、requestId 对上响应头），返回解析后的内容。 */
  public ErrorResponse assertError(HttpResponse<String> response, int status, String code) {
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(status);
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

  /** 把响应的正文解析成键的集合（“没有任何数据”的断言用）。 */
  public Set<String> bodyKeys(HttpResponse<String> response) {
    return objectMapper
        .readValue(response.body(), new TypeReference<Map<String, Object>>() {})
        .keySet();
  }

  /** 把一个 Map 序列化成 JSON 正文（Map 里放 UUID 会序列化成字符串）。 */
  public static String json(Map<String, Object> pairs) {
    return JSON.writeValueAsString(pairs);
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  public static String suffix() {
    return TestNames.randomSuffix();
  }

  private static String cookieHeader(String token) {
    return SessionCookies.NAME + "=" + token;
  }
}
