package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.AuthService;
import io.github.cwowhappy.familyfinance.account.application.dto.EmptyResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.LoginRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.LoginResult;
import io.github.cwowhappy.familyfinance.account.application.dto.RegisterRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 注册、登录、退出的接口（设计 2.1 节）。三个接口都是公开的，注册和登录的成功 响应里带上新的会话令牌写的 Cookie，退出把 Cookie 清掉。
 *
 * <p>编排 {@code AuthService} 不在事务里（口令的散列在事务外，代码规范 3.8 第 4 条）。客户端的信息由 Controller 从请求里读出来包成 {@link
 * io.github.cwowhappy.familyfinance.shared.application.ClientInfo ClientInfo}
 * 交给应用服务；当前的用户由参数解析器按类型接进来（设计 2.4 节）。
 */
@RestController
public class AuthController {

  /** 注册（公开）。 */
  public static final String PATH_REGISTER = "/api/v1/auth/register";

  /** 登录（公开）。 */
  public static final String PATH_LOGIN = "/api/v1/auth/login";

  /** 退出登录（公开；没有正文，不声明 consumes）。 */
  public static final String PATH_LOGOUT = "/api/v1/auth/logout";

  private final AuthService authService;

  public AuthController(AuthService authService) {
    this.authService = authService;
  }

  /**
   * 注册（FS-ACC-01）：成功就是登录，返回 201 和用户对象，会话令牌写进 Cookie。
   *
   * @param request 注册的内容（邀请码、用户名、口令、可选的昵称）
   * @return 新注册的用户
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）。
  // 错误响应的声明补高频几条（F-003 遗留 6 的另一半），错误列照 FS-ACC-01 异常第 1 到 3 条。
  // 成功响应的 schema 也显式写：加了 @ApiResponses 之后 springdoc 不再推断 200，只把返回类型的 schema 挂到最后一个没写 content 的声明上——
  // 201 不写 content 时现在恰好对，但后面再加一条没写 content 的声明就会被挪走（Task 6 修复轮的复审指出）
  @ApiResponses({
    @ApiResponse(
        responseCode = "201",
        description = "注册成功，返回新建的用户",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = UserResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description =
            "VALIDATION_FAILED（各字段的必填、格式与宽松上限）、ACC_INVITE_CODE_INVALID、ACC_USERNAME_TAKEN、"
                + "ACC_PASSWORD_WEAK、ACC_PASSWORD_EQUALS_USERNAME",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_REGISTER, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<UserResponse> register(
      @Valid @RequestBody RegisterRequest request,
      HttpServletRequest servletRequest,
      HttpServletResponse response) {
    LoginResult result = authService.register(request, ClientRequests.of(servletRequest));
    SessionCookies.set(response, result.tokenValue(), servletRequest.isSecure());
    return ResponseEntity.status(HttpStatus.CREATED).body(result.user());
  }

  /**
   * 登录（FS-ACC-01）：口令校验通过后开一个新会话，返回 200 和用户对象，会话令牌写进 Cookie。
   *
   * @param request 登录的内容（用户名、口令）
   * @return 登录的用户
   */
  // 错误响应的声明补高频几条（F-003 遗留 6 的另一半），错误列照 FS-ACC-01 异常第 4、5 条。
  // 成功的 200 也要显式声明：springdoc 一旦见到 @ApiResponses 就不再输出推断的 200，不写它成功响应就从契约里消失
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = UserResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description =
            "VALIDATION_FAILED（username、password 的 NOT_BLANK）、ACC_INVALID_CREDENTIALS、ACC_ACCOUNT_LOCKED",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_LOGIN, consumes = MediaType.APPLICATION_JSON_VALUE)
  public UserResponse login(
      @Valid @RequestBody LoginRequest request,
      HttpServletRequest servletRequest,
      HttpServletResponse response) {
    LoginResult result = authService.login(request, ClientRequests.of(servletRequest));
    SessionCookies.set(response, result.tokenValue(), servletRequest.isSecure());
    return result.user();
  }

  /**
   * 退出登录（安全设计 3.1 第 4 条）：带着有效会话时结束它并记审计；没带或 Cookie 已失效时 什么都不做。两种情况都返回 200、空对象，并清除 Cookie。
   *
   * @param current 当前的用户（没登录时是 null）
   * @return 空对象
   */
  @PostMapping(PATH_LOGOUT)
  public EmptyResponse logout(
      CurrentUser current, HttpServletRequest servletRequest, HttpServletResponse response) {
    if (current != null) {
      authService.logout(current.userId(), current.sessionId(), ClientRequests.of(servletRequest));
    }
    SessionCookies.clear(response);
    return new EmptyResponse();
  }
}
