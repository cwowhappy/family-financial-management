package io.github.cwowhappy.familyfinance.shared.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * 同源请求过滤器的测试：改状态的请求必须来自本站（SEC-I01 到 SEC-I04，安全设计 3.2 节，决策 04）。
 *
 * <p>用独立环境的 MockMvc，不启动整个服务。过滤器拒绝时自己写出 403，请求不到控制器。
 */
class SameOriginRequestFilterTest {

  /** 控制器返回的正文，用来断言请求有没有到达控制器。 */
  private static final String CONTROLLER_BODY = "controller-reached";

  private static final String PATH = "/api/v1/any";

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    SameOriginRequestFilter filter =
        new SameOriginRequestFilter(new RestApiErrorWriter(new ObjectMapper()));
    mockMvc =
        MockMvcBuilders.standaloneSetup(new AllMethodsController()).addFilters(filter).build();
  }

  @ParameterizedTest(name = "Sec-Fetch-Site 是 {0}、方法 {1}")
  @CsvSource({
    "cross-site,POST",
    "cross-site,PUT",
    "cross-site,PATCH",
    "cross-site,DELETE",
    "same-site,POST",
    "same-site,PUT",
    "same-site,PATCH",
    "same-site,DELETE",
  })
  @DisplayName("跨站的改状态请求：403、统一的错误格式，不到控制器")
  void crossSiteStateChangingRequestsAreRejected(String fetchSite, String method) throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.valueOf(method), PATH)
                .header("Sec-Fetch-Site", fetchSite)
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("FORBIDDEN"))
        .andExpect(content().string(not(containsString(CONTROLLER_BODY))));
  }

  @ParameterizedTest(name = "Sec-Fetch-Site 是 {0}")
  @CsvSource({"same-origin", "none"})
  @DisplayName("Sec-Fetch-Site 是 same-origin 或 none：放行")
  void trustedFetchSitesAreAccepted(String fetchSite) throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Sec-Fetch-Site", fetchSite)
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
  }

  @Test
  @DisplayName("GET 请求不检查：带了跨站的请求头和不支持的内容类型也放行")
  void getRequestsAreNotChecked() throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.GET, PATH)
                .header("Sec-Fetch-Site", "cross-site")
                .header("Origin", "https://evil.example")
                .contentType(MediaType.TEXT_PLAIN))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
  }

  @Test
  @DisplayName("没有 Sec-Fetch-Site 时比较 Origin：同源放行、跨站拒绝、不带 Origin 放行")
  void originIsComparedWhenFetchSiteAbsent() throws Exception {
    // 独立环境的 MockMvc 里，请求自己的协议、主机、端口是 http、localhost、80
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Origin", "http://localhost")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Origin", "https://evil.example")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    // 协议和端口一样、只差主机：也是跨站。钉住主机是比较的一部分
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Origin", "http://evil.example")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(request(HttpMethod.POST, PATH).contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
  }

  @ParameterizedTest(name = "Origin 是 {0}")
  @CsvSource({
    "http://localhost/any",
    "http://localhost?q=1",
    "http://user@localhost",
    "http://localhost#f",
    "http://localhost/",
  })
  @DisplayName("带了路径、查询串、userinfo 或 fragment 的 Origin：按跨站处理")
  void originsWithExtraPartsAreRejected(String origin) throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Origin", origin)
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("Origin 的协议没有公认的默认端口且不带端口：按跨站处理")
  void originWithUnknownSchemeAndOmittedPortIsRejected() throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .with(config -> {
                  config.setScheme("wss");
                  return config;
                })
                .header("Origin", "wss://localhost")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("方法名不是规范的大写（例如小写的 post）：一样检查，跨站的拒绝")
  void lowercaseMethodNamesAreCheckedToo() throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .with(config -> {
                  config.setMethod("post");
                  return config;
                })
                .header("Sec-Fetch-Site", "cross-site")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @ParameterizedTest(name = "Content-Type 是 {0}")
  @CsvSource({
    "text/plain",
    "application/x-www-form-urlencoded",
    "multipart/form-data",
  })
  @DisplayName("不是 application/json 的内容类型：403")
  void nonJsonContentTypesAreRejected(String contentType) throws Exception {
    mockMvc
        .perform(request(HttpMethod.POST, PATH).header("Content-Type", contentType))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  @DisplayName("application/json 带参数（charset）：放行")
  void jsonWithCharsetIsAccepted() throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH).header("Content-Type", "application/json;charset=utf-8"))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
  }

  @Test
  @DisplayName("不带 Content-Type 的请求（例如没有正文的退出登录）：放行")
  void requestWithoutContentTypeIsAccepted() throws Exception {
    mockMvc
        .perform(request(HttpMethod.POST, PATH))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
  }

  /** 对各方法都返回 200 的测试控制器。 */
  @RestController
  static class AllMethodsController {

    @RequestMapping(PATH)
    String any() {
      return CONTROLLER_BODY;
    }
  }
}
