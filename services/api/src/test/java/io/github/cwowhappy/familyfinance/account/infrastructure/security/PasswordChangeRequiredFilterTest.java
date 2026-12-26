package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.RestApiErrorWriter;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/**
 * 必须先改密码的过滤器的测试（修复轮复审补充）：放行的接口照常通过；解析路由用的路径时出了预料之外的异常（例如畸形的百分号编码）， 响应是统一的 500、{@code
 * INTERNAL_ERROR}，不放行也不漏出容器的错误页。
 *
 * <p>用独立环境的 MockMvc，不启动整个服务：安全上下文里直接放一个“必须先改密码”的当前用户，控制器只映射放行的那个路径。 畸形的编码不能经过 {@code URI}
 * 的解析，所以用后置处理器直接改请求里的原始路径。
 */
class PasswordChangeRequiredFilterTest {

  private static final UUID USER_ID = UUID.fromString("0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d");

  private static final UUID SESSION_ID = UUID.fromString("0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e");

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.standaloneSetup(new MeController())
            .addFilters(
                new PasswordChangeRequiredFilter(new RestApiErrorWriter(new ObjectMapper())))
            .build();
  }

  @AfterEach
  void clearSecurityContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  @DisplayName("必须先改密码的用户看自己的资料：放行")
  void allowedPathPassesThrough() throws Exception {
    loginAsPasswordChangeRequiredUser();

    mockMvc.perform(get("/api/v1/users/me")).andExpect(status().isOk());
  }

  @Test
  @DisplayName("不是放行的接口：403、ACC_PASSWORD_CHANGE_REQUIRED，不到控制器")
  void otherPathIsBlocked() throws Exception {
    loginAsPasswordChangeRequiredUser();

    mockMvc
        .perform(get("/api/v1/ledgers"))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("ACC_PASSWORD_CHANGE_REQUIRED"));
  }

  @Test
  @DisplayName("解析路由用的路径时出了预料之外的异常（畸形的百分号编码）：500、INTERNAL_ERROR 的统一错误结构，不放行")
  void unexpectedFailureReturnsUnifiedInternalError() throws Exception {
    loginAsPasswordChangeRequiredUser();

    mockMvc
        .perform(get("/api/v1/users/me").with(rawRequestUri("/api/v1/%zz")))
        .andExpect(status().isInternalServerError())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
        .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
        .andExpect(jsonPath("$.message").value("服务端出了问题，请稍后再试"));
  }

  /** 安全上下文里放一个处在“必须先改密码”状态的当前用户。 */
  private static void loginAsPasswordChangeRequiredUser() {
    CurrentUser currentUser = new CurrentUser(USER_ID, SESSION_ID, true);
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(currentUser, "n/a", "ROLE_USER"));
  }

  /** 直接改写请求里的原始路径：畸形的编码过不了 URI 的解析，只能这样送进去。 */
  private static RequestPostProcessor rawRequestUri(String requestUri) {
    return request -> {
      request.setRequestURI(requestUri);
      return request;
    };
  }

  /** 只映射放行的那个路径的控制器。 */
  @RestController
  static class MeController {

    @GetMapping("/api/v1/users/me")
    ResponseEntity<Void> me() {
      return ResponseEntity.ok().build();
    }
  }
}
