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
    // 比较按 Host 请求头（F-006 决策 11）：独立环境的 MockMvc 不会自动带 Host，
    // 带 Origin 的请求显式补上 Host: localhost——Origin 省略端口按其协议的默认端口（80）补，
    // Host 省略端口按还原协议（http→80）补，两边同值
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Host", "localhost")
                .header("Origin", "http://localhost")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Host", "localhost")
                .header("Origin", "https://evil.example")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    // 协议和端口一样、只差主机：也是跨站。钉住主机是比较的一部分
    mockMvc
        .perform(
            request(HttpMethod.POST, PATH)
                .header("Host", "localhost")
                .header("Origin", "http://evil.example")
                .contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    mockMvc
        .perform(request(HttpMethod.POST, PATH).contentType(MediaType.APPLICATION_JSON))
        .andExpect(status().isOk())
        .andExpect(content().string(CONTROLLER_BODY));
  }

  @ParameterizedTest(name = "Host 是 {0}、Origin 是 {1}：{2}")
  @CsvSource({
    // HRD-U01 ① Host 带非默认端口 8088、Origin 同主机同端口：放行——对外端口不是默认端口的同源请求，
    // 反向代理后面的真实链路里（Tomcat 按还原协议取默认端口）按 getServerPort() 比较的旧实现会误拒；
    // 独立环境的 MockMvc 里 getServerPort() 跟着 Host 请求头走，这条钉住的是新实现的放行规则
    "localhost:8088, http://localhost:8088, 放行",
    // ② Origin 省略端口按其协议的默认端口（80）补，和 Host 的 8088 比不上
    "localhost:8088, http://localhost, 403",
    // ③ 主机不同、端口相同：跨站
    "localhost:8088, http://evil.example:8088, 403",
    // ④ Host 缺失：浏览器必带，缺失按跨站。Origin 取同源形状的 http://localhost——这条 403 只能来自“Host 缺失”这条规则本身
    // （旧实现比的是 getServerName()/getServerPort()，此时是 localhost:80，会被它放行）
    ", http://localhost, 403",
    // ⑤ Host 畸形（夹着空白字符）：解析不出，按跨站
    "not a host, http://localhost:8088, 403",
    // ⑥ Origin 带路径等杂质：既有拒绝照旧
    "localhost:8088, http://localhost:8088/settings, 403",
    // ⑦ 现状场景：Host 省略端口按还原协议（http→80）补，与 Origin 同值：放行
    "localhost, http://localhost, 放行",
    // IPv6 字面量带方括号：能拆出主机和端口（URI.getHost() 返回带方括号的形式，比较时两边都去掉）
    "[::1]:8088, http://[::1]:8088, 放行",
    // ── 修复轮补的解析边界（每行都带同源形状的 Origin，钉住 fail-closed 的拒绝分支）──
    // Host 全空白：缺失之外的另一种“没有可核对的 Host”
    "' ', http://localhost:8088, 403",
    // 夹着空白字符（带端口的形状）：解析不出
    "local host:8088, http://localhost:8088, 403",
    // 方括号不配对：解析不出
    "[::1, http://[::1]:8088, 403",
    // ] 后面跟的不是端口：解析不出
    "[::1]x, http://[::1]:8088, 403",
    // 方括号形式不带端口：Host 一侧去方括号、端口按还原协议（http→80）补，和 Origin 同值放行
    "[::1], http://[::1], 放行",
    // 端口是空串：不算端口，整体当裸主机名（“localhost:”），和 Origin 比不上
    "localhost:, http://localhost:8088, 403",
    // 端口超出 int（Integer.parseInt 抛）：解析不出
    "localhost:99999999999, http://localhost:8088, 403",
    // 空主机：解析不出
    ":8088, http://localhost:8088, 403",
    // 端口不是 ASCII 数字（阿拉伯-印度数字，isDigits 收窄后不认）：整体当裸主机名，和 Origin 比不上
    "localhost:٨٠٨٨, http://localhost:8088, 403",
    // 整条分支评审 B 路补的边界：Host 的主机大写——主机的比较不区分大小写（hostsEqual 的 equalsIgnoreCase）
    "LOCALHOST:8088, http://localhost:8088, 放行",
    // 整条分支评审 B 路补的边界：Origin 的主机大写——同上
    "localhost:8088, http://LOCALHOST:8088, 放行",
    // 整条分支评审 B 路补的边界：Origin 的协议大写（URI 原样返回“HTTP”）——协议的比较也不区分大小写
    "localhost:8088, HTTP://localhost:8088, 放行",
  })
  @DisplayName("不带 Sec-Fetch-Site 时 Origin 的主机与端口按 Host 请求头比较（HRD-U01）")
  void originIsComparedAgainstHostHeader(String host, String origin, String expectation)
      throws Exception {
    // @CsvSource 里空着的字段是 null：对应不带 Host 请求头的请求（MockMvc 只带显式设置的头）
    var requestBuilder = request(HttpMethod.POST, PATH).header("Origin", origin);
    if (host != null) {
      requestBuilder = requestBuilder.header("Host", host);
    }
    var resultActions = mockMvc.perform(requestBuilder.contentType(MediaType.APPLICATION_JSON));
    if ("放行".equals(expectation)) {
      resultActions.andExpect(status().isOk()).andExpect(content().string(CONTROLLER_BODY));
    } else {
      resultActions
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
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
                // 带上 Host：让 403 来自“wss 没有默认端口、省略的端口补不出来”，不是 Host 缺失
                .header("Host", "localhost")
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
