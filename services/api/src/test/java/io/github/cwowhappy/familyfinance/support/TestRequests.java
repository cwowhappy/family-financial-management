package io.github.cwowhappy.familyfinance.support;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import tools.jackson.databind.ObjectMapper;

/**
 * 认证相关接口的测试请求：注册、登录的 JSON 请求体，带代理地址的 POST，带会话 Cookie 的 GET。
 *
 * <p>客户端的地址进 {@code X-Forwarded-For}（接口服务按 {@code server.forward-headers-strategy: native}
 * 还原成客户端地址）， 每条用例用 {@link TestClients} 分配自己的地址，限流的计数不会在用例之间串。
 */
public final class TestRequests {

  private final HttpClient client;

  private final ObjectMapper objectMapper;

  private final int port;

  public TestRequests(int port, ObjectMapper objectMapper) {
    this.client = HttpClient.newHttpClient();
    this.objectMapper = objectMapper;
    this.port = port;
  }

  /** 请求的组装起点：指向测试实例的服务端口，请求头和正文由用例接着设。 */
  public HttpRequest.Builder builder(String path) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
  }

  /** 发一个组装好的请求。 */
  public HttpResponse<String> send(HttpRequest request) throws IOException, InterruptedException {
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  /** 注册的请求体：传 null 的字段不出现在 JSON 里（等价于字段缺失）。 */
  public String registerBody(String inviteCode, String username, String password, String nickname) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (inviteCode != null) {
      body.put("inviteCode", inviteCode);
    }
    if (username != null) {
      body.put("username", username);
    }
    if (password != null) {
      body.put("password", password);
    }
    if (nickname != null) {
      body.put("nickname", nickname);
    }
    return objectMapper.writeValueAsString(body);
  }

  /** 登录的请求体：传 null 的字段不出现在 JSON 里（等价于字段缺失）。 */
  public String loginBody(String username, String password) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (username != null) {
      body.put("username", username);
    }
    if (password != null) {
      body.put("password", password);
    }
    return objectMapper.writeValueAsString(body);
  }

  /** 修改密码的请求体：传 null 的字段不出现在 JSON 里（等价于字段缺失）。 */
  public String changePasswordBody(String currentPassword, String newPassword) {
    Map<String, Object> body = new LinkedHashMap<>();
    if (currentPassword != null) {
      body.put("currentPassword", currentPassword);
    }
    if (newPassword != null) {
      body.put("newPassword", newPassword);
    }
    return objectMapper.writeValueAsString(body);
  }

  /** 从给定的客户端地址发一个 JSON 的 POST。 */
  public HttpResponse<String> postJson(String fromAddress, String path, String jsonBody)
      throws IOException, InterruptedException {
    return post(fromAddress, path, jsonBody, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 从给定的客户端地址发一个 POST，请求头由用例指定。 */
  public HttpResponse<String> post(
      String fromAddress, String path, String body, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        builder(path)
            .header("X-Forwarded-For", fromAddress)
            .POST(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(request::header);
    return send(request.build());
  }

  /** 没有正文、也不带 Content-Type 的 POST（同源的检查对没有正文的请求放行，例如退出登录）。 {@code token} 为空时不带 Cookie。 */
  public HttpResponse<String> postNoBody(String path, String token)
      throws IOException, InterruptedException {
    return postNoBody(path, token, Map.of());
  }

  /**
   * 没有正文的 POST，请求头由用例指定（跨站、内容类型的用例要给 Sec-Fetch-Site 或 Content-Type）。 {@code token} 为空时不带 Cookie。
   */
  public HttpResponse<String> postNoBody(String path, String token, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request = builder(path).POST(HttpRequest.BodyPublishers.noBody());
    if (token != null) {
      request.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(request::header);
    return send(request.build());
  }

  /** 发一个带会话 Cookie 的 JSON PUT（修改密码用）；token 为空时不带 Cookie。 */
  public HttpResponse<String> putJson(String path, String token, String jsonBody)
      throws IOException, InterruptedException {
    return put(path, token, jsonBody, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 发一个带会话 Cookie 的 PUT，请求头由用例指定；token 为空时不带 Cookie。 */
  public HttpResponse<String> put(
      String path, String token, String body, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request = builder(path).PUT(HttpRequest.BodyPublishers.ofString(body));
    if (token != null) {
      request.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(request::header);
    return send(request.build());
  }

  /** 发一个带会话 Cookie 的 DELETE，没有正文，请求头由用例指定（结束会话用）；token 为空时不带 Cookie。 */
  public HttpResponse<String> deleteNoBody(String path, String token, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request = builder(path).DELETE();
    if (token != null) {
      request.header(HttpHeaders.COOKIE, cookieHeader(token));
    }
    headers.forEach(request::header);
    return send(request.build());
  }

  /** 发一个带会话 Cookie 的 GET。 */
  public HttpResponse<String> getWithCookie(String path, String token)
      throws IOException, InterruptedException {
    return send(builder(path).header(HttpHeaders.COOKIE, cookieHeader(token)).GET().build());
  }

  private static String cookieHeader(String token) {
    return SessionCookies.NAME + "=" + token;
  }
}
