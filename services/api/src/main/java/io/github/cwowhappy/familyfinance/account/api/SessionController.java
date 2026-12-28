package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.AuthService;
import io.github.cwowhappy.familyfinance.account.application.SessionService;
import io.github.cwowhappy.familyfinance.account.application.dto.SessionListResponse;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 会话的接口（设计 2.2 节）：会话列表和结束会话。
 *
 * <p>查询和结束都带当前用户的标识——会话属于别的用户或不存在时都返回 404，不区分（设计 2.5 节， GR-03），响应里没有任何数据。当前的用户由参数解析器按类型接进来（设计 2.4
 * 节）。
 */
@RestController
public class SessionController {

  /** 会话列表（设计 2.2 节）。 */
  public static final String PATH_SESSIONS = "/api/v1/auth/sessions";

  /** 结束会话（设计 2.2 节）。 */
  public static final String PATH_SESSION = "/api/v1/auth/sessions/{sessionId}";

  private final SessionService sessionService;

  private final AuthService authService;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public SessionController(SessionService sessionService, AuthService authService, Clock clock) {
    this.sessionService = sessionService;
    this.authService = authService;
    this.clock = clock;
  }

  /**
   * 会话列表（安全设计 3.1 第 5 条，验收 15）：当前可用的会话，按最近使用时间倒序， 标出哪一个是发这次请求的会话。令牌的散列值不出去（安全设计 3.1）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @return 当前可用的会话
   */
  @GetMapping(PATH_SESSIONS)
  public SessionListResponse list(CurrentUser current) {
    return new SessionListResponse(
        sessionService.listUsable(current.userId(), current.sessionId(), Instant.now(clock)));
  }

  /**
   * 结束会话（安全设计 3.1 第 4 条，验收 15）：会话不存在或者属于别的用户时都是 404（设计 2.5 节）， 也不返回任何数据。结束的是当前会话时同时清除
   * Cookie，等同退出登录（ACC-I46）——退出的审计和 {@code POST /auth/logout} 一致， 撤销和审计在 {@code UserService.logout}
   * 的同一个事务里（整条分支评审的轻微问题 4）。
   *
   * @param sessionId 要结束的会话，取自路径（设计 2.5 节：标识只从路径里取）
   * @param current 当前的用户
   * @param servletRequest 客户端的信息从这里读（结束的是当前会话时写退出的审计）
   * @param response 结束的是当前会话时把 Cookie 清掉
   * @return 204，没有正文
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "会话已结束，没有返回的内容")
  @DeleteMapping(PATH_SESSION)
  public ResponseEntity<Void> revoke(
      @PathVariable UUID sessionId,
      CurrentUser current,
      HttpServletRequest servletRequest,
      HttpServletResponse response) {
    if (sessionId.equals(current.sessionId())) {
      // 结束的是当前会话：和退出登录同一条编排（撤销 + 审计 + 清 Cookie），只是响应是 204
      authService.logout(current.userId(), sessionId, ClientRequests.of(servletRequest));
      SessionCookies.clear(response);
      return ResponseEntity.noContent().build();
    }
    boolean found = sessionService.revoke(sessionId, current.userId(), Instant.now(clock));
    if (!found) {
      // 别人的会话和不存在的是同一个口径（GR-03），不返回任何数据
      throw new DomainException(GlobalErrorCode.NOT_FOUND, "会话不存在");
    }
    return ResponseEntity.noContent().build();
  }
}
