package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.PasswordService;
import io.github.cwowhappy.familyfinance.account.application.UserService;
import io.github.cwowhappy.familyfinance.account.application.dto.ChangePasswordRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrentLedgerResponse;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录账号的接口（设计 2.2 节）：自己的资料、修改密码、记住当前选中的账本。
 *
 * <p>当前的用户由参数解析器按类型接进来，客户端的信息由 Controller 读出来包成 {@link
 * io.github.cwowhappy.familyfinance.shared.application.ClientInfo ClientInfo} 交给应用服务； 应用服务不碰 {@code
 * SecurityContextHolder} 和 {@code HttpServletRequest}（设计 2.4 节）。接口只读写当前用户自己的数据（设计 2.5 节）。
 *
 * <p>选中的账本归 {@code ledger} 模块管：这里只把当前用户的标识和请求体里的账本标识 交给那个模块的应用服务（模块之间只调用对方应用层，代码规范 3.4）。
 */
@RestController
public class UserController {

  /** 当前用户的资料（设计 2.2 节）。 */
  public static final String PATH_ME = "/api/v1/users/me";

  /** 修改密码（设计 2.2 节）。 */
  public static final String PATH_PASSWORD = "/api/v1/users/me/password";

  /** 记住当前选中的账本（FS-ACC-07 第 2 步）。 */
  public static final String PATH_CURRENT_LEDGER = "/api/v1/users/me/current-ledger";

  private final UserService userService;

  private final PasswordService passwordService;

  private final LedgerSelectionService ledgerSelectionService;

  public UserController(
      UserService userService,
      PasswordService passwordService,
      LedgerSelectionService ledgerSelectionService) {
    this.userService = userService;
    this.passwordService = passwordService;
    this.ledgerSelectionService = ledgerSelectionService;
  }

  /**
   * 当前用户的资料（FS-ACC-01 账号安全，验收 18）：过滤器已认证，用户取自认证结果（设计 2.5 节）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @return 用户自己的资料
   */
  @GetMapping(PATH_ME)
  public UserResponse me(CurrentUser current) {
    return userService.get(current.userId());
  }

  /**
   * 修改密码（FS-ACC-01 账号安全第 6 步，验收 16）：编排 {@code PasswordService} 不在事务里——
   * 当前口令的校验和新口令的散列一次要几十毫秒，必须在事务外面（代码规范 3.8 第 4 条）； 事务的边界在 {@code UserService.changePassword}。成功后
   * {@code mustChangePassword} 已是 false。
   *
   * @param current 当前的用户
   * @param request 当前的口令和新口令
   * @param servletRequest 客户端的信息从这里读
   * @return 改完之后的用户
   */
  // 错误响应的声明补高频几条（F-003 遗留 6 的另一半），错误列照 FS-ACC-01 账号安全第 6 步和异常第 3 条。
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
            "VALIDATION_FAILED（currentPassword、newPassword 的 NOT_BLANK 与宽松上限）、ACC_WRONG_CURRENT_PASSWORD、"
                + "ACC_PASSWORD_WEAK、ACC_PASSWORD_EQUALS_USERNAME",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PutMapping(value = PATH_PASSWORD, consumes = MediaType.APPLICATION_JSON_VALUE)
  public UserResponse changePassword(
      CurrentUser current,
      @Valid @RequestBody ChangePasswordRequest request,
      HttpServletRequest servletRequest) {
    return passwordService.change(
        current.userId(), current.sessionId(), request, ClientRequests.of(servletRequest));
  }

  /**
   * 记住当前选中的账本（FS-ACC-07 第 2 步）：先校验对目标账本有读取权限（GR-03）， 记下之后跨会话都用它（决策 05）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param request 要选中的账本的标识
   * @return 记下的账本的标识
   */
  @PutMapping(value = PATH_CURRENT_LEDGER, consumes = MediaType.APPLICATION_JSON_VALUE)
  public CurrentLedgerResponse selectCurrentLedger(
      CurrentUser current, @Valid @RequestBody SelectCurrentLedgerRequest request) {
    UUID ledgerId = ledgerSelectionService.select(current.userId(), request.ledgerId());
    return new CurrentLedgerResponse(ledgerId);
  }

  /** 请求体：要选中的账本的标识。 */
  record SelectCurrentLedgerRequest(@NotNull(message = "账本的标识不能为空") UUID ledgerId) {}
}
