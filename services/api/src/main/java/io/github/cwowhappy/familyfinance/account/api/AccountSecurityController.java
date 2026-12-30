package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.AccountSecurityService;
import io.github.cwowhappy.familyfinance.account.application.dto.BindPhoneRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.EmptyResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.SendPhoneCodeRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UnbindByPasswordRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.WechatAuthorizationResponse;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账号安全的接口（F-006 设计 2.2 节）：绑定验证码的发送、绑定手机号、解绑手机号（解绑用动作子路径，决策 15； 成功 200 带更新后的用户，不用
 * 204）、微信授权的发起与回调、解绑微信。都是“本人”的资源：用户取自认证结果，接口只读写当前用户自己的绑定； 微信回调是例外——目标用户取自 state 行（浏览器从微信跳回来的
 * GET，不靠会话），是公开路径。
 *
 * <p>编排 {@code AccountSecurityService} 不在事务里——验证码的散列、短信的发送、微信的换 openid 是出网的调用， 必须在事务外面（代码规范 3.8 第 4
 * 条）；事务的边界在 {@code UserService} 的落库方法上（设计 1.5 节）。 发码对“手机号已被别的账号绑定”这样的业务错误也返回统一的错误响应（{@code ACC_}
 * 开头的码一律 422）。这几条接口不改资金，不要求 {@code Idempotency-Key}（全局约束；重复提交要么幂等、要么是明确的错误， 照 {@code
 * FamilyController} 对家庭写接口的既有注释口径）。
 */
@RestController
public class AccountSecurityController {

  /** 发绑定验证码（F-006 设计 2.2 节）。 */
  public static final String PATH_PHONE_CODE = UserController.PATH_ME + "/phone/code";

  /** 绑定手机号（F-006 设计 2.2 节）。 */
  public static final String PATH_PHONE = UserController.PATH_ME + "/phone";

  /** 解绑手机号（F-006 决策 15 的动作子路径）。 */
  public static final String PATH_PHONE_UNBIND = UserController.PATH_ME + "/phone/unbind";

  /** 发起微信授权（F-006 设计 2.2 节）。 */
  public static final String PATH_WECHAT_AUTHORIZATIONS =
      UserController.PATH_ME + "/wechat/authorizations";

  /** 解绑微信（F-006 决策 15 的动作子路径）。 */
  public static final String PATH_WECHAT_UNBIND = UserController.PATH_ME + "/wechat/unbind";

  /** 微信授权的回调（公开路径，浏览器从微信跳回来的 GET；设计 2.2、2.6 节）。 */
  public static final String PATH_WECHAT_CALLBACK = "/api/v1/auth/wechat/callback";

  private final AccountSecurityService accountSecurityService;

  public AccountSecurityController(AccountSecurityService accountSecurityService) {
    this.accountSecurityService = accountSecurityService;
  }

  /**
   * 发绑定验证码（需求第 4 条；FS-ACC-01 处理逻辑第 6 步）：成功是 200 的空对象（照退出登录的 {@code EmptyResponse}）。
   *
   * @param current 当前的用户
   * @param request 要绑定的手机号
   * @param servletRequest 客户端的信息从这里读
   */
  // 错误响应的声明照设计 2.2 节的错误列（F-003 遗留 6 的另一半：每个接口都声明错误响应）。
  // 成功的 2xx 也要显式声明：springdoc 一旦见到 @ApiResponses 就不再输出推断的 200，不写它成功响应就从契约里消失
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = EmptyResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description =
            "VALIDATION_FAILED（phone 的 NOT_BLANK、INVALID_FORMAT）、ACC_PHONE_ALREADY_BOUND、"
                + "ACC_PHONE_TAKEN、ACC_SMS_TOO_FREQUENT、ACC_SMS_DAILY_LIMIT_REACHED、ACC_SMS_SEND_FAILED",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    // 429 的正文也是统一的错误 JSON（RestApiErrorWriter 写出）
    @ApiResponse(
        responseCode = "429",
        description = "按用户每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_PHONE_CODE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public EmptyResponse sendPhoneCode(
      CurrentUser current,
      @Valid @RequestBody SendPhoneCodeRequest request,
      HttpServletRequest servletRequest) {
    accountSecurityService.sendPhoneCode(
        current.userId(), request, ClientRequests.of(servletRequest));
    return new EmptyResponse();
  }

  /**
   * 绑定手机号（需求第 4 条；FS-ACC-01 处理逻辑第 7 步）：校验验证码、原子消费、落库和审计， 成功 200 带绑定后的用户（本人看到完整的号码）。
   *
   * @param current 当前的用户
   * @param request 要绑定的手机号和收到的验证码
   * @param servletRequest 客户端的信息从这里读
   * @return 绑定之后的用户
   */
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
            "VALIDATION_FAILED（phone、code 的 NOT_BLANK、INVALID_FORMAT）、ACC_VERIFICATION_CODE_INVALID、"
                + "ACC_VERIFICATION_CODE_REVOKED、ACC_PHONE_ALREADY_BOUND、ACC_PHONE_TAKEN",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "429",
        description = "按用户每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_PHONE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public UserResponse bindPhone(
      CurrentUser current,
      @Valid @RequestBody BindPhoneRequest request,
      HttpServletRequest servletRequest) {
    return accountSecurityService.bindPhone(
        current.userId(), request, ClientRequests.of(servletRequest));
  }

  /**
   * 解绑手机号（需求第 13 条）：当前口令不对或没绑定时是统一的错误响应；成功 200 带解绑后的用户， 解绑不动会话（补充说明第 9 条）。
   *
   * @param current 当前的用户
   * @param request 当前的口令
   * @param servletRequest 客户端的信息从这里读
   * @return 解绑之后的用户
   */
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
            "VALIDATION_FAILED（currentPassword 的 NOT_BLANK、宽松上限）、ACC_WRONG_CURRENT_PASSWORD、"
                + "ACC_PHONE_NOT_BOUND",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "429",
        description = "按用户每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_PHONE_UNBIND, consumes = MediaType.APPLICATION_JSON_VALUE)
  public UserResponse unbindPhone(
      CurrentUser current,
      @Valid @RequestBody UnbindByPasswordRequest request,
      HttpServletRequest servletRequest) {
    return accountSecurityService.unbindPhone(
        current.userId(), request, ClientRequests.of(servletRequest));
  }

  /**
   * 发起微信授权（需求第 17 条；FS-ACC-01 账号安全第 7 步）：生成一次性的 state 落库， 返回跳转到微信（替身回到本站回调）要打开的地址。无正文。
   *
   * @param current 当前的用户
   * @param servletRequest 客户端的信息从这里读
   * @return 带授权地址
   */
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = WechatAuthorizationResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description = "ACC_WECHAT_ALREADY_BOUND（已绑定微信的账号再发起授权）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "429",
        description = "按用户每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(PATH_WECHAT_AUTHORIZATIONS)
  public WechatAuthorizationResponse startWechatBinding(
      CurrentUser current, HttpServletRequest servletRequest) {
    return accountSecurityService.startWechatBinding(
        current.userId(), ClientRequests.of(servletRequest));
  }

  /**
   * 解绑微信（需求第 23 条）：当前口令不对或没绑定时是统一的错误响应；成功 200 带解绑后的用户， 解绑不动会话（补充说明第 9 条）。
   *
   * @param current 当前的用户
   * @param request 当前的口令
   * @param servletRequest 客户端的信息从这里读
   * @return 解绑之后的用户
   */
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
            "VALIDATION_FAILED（currentPassword 的 NOT_BLANK、宽松上限）、ACC_WRONG_CURRENT_PASSWORD、"
                + "ACC_WECHAT_NOT_BOUND",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "429",
        description = "按用户每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_WECHAT_UNBIND, consumes = MediaType.APPLICATION_JSON_VALUE)
  public UserResponse unbindWechat(
      CurrentUser current,
      @Valid @RequestBody UnbindByPasswordRequest request,
      HttpServletRequest servletRequest) {
    return accountSecurityService.unbindWechat(
        current.userId(), request, ClientRequests.of(servletRequest));
  }

  /**
   * 微信授权的回调（需求第 18、19、20 条；FS-ACC-01 账号安全第 8 步；设计 2.2 节）：服务端处理的浏览器重定向， 不经过前端。{@code code}/{@code
   * state} 两个查询参数按可缺声明（用户取消授权时微信回跳不带 code）， 缺了也走 {@code wechat=failed} 的重定向，不落成 400 或 422 的
   * JSON。成功是 {@code wechat=bound}、这个微信已被其它账号使用是 {@code wechat=taken}、 其余一律 {@code
   * wechat=failed}——302 没有响应体，失败也是重定向。
   *
   * @param code 微信重定向带来的授权码，可缺
   * @param state 发起授权时带出去的一次性值，可缺
   * @param servletRequest 客户端的信息从这里读
   * @return 302 到 {@code <public-base-url>/settings/account?wechat=bound|taken|failed}
   */
  @Operation(operationId = "wechatCallback")
  @ApiResponse(
      responseCode = "302",
      description = "重定向到站点的账号安全页（?wechat=bound|taken|failed）：没有响应体，失败也是重定向")
  @GetMapping(PATH_WECHAT_CALLBACK)
  public ResponseEntity<Void> wechatCallback(
      @RequestParam(required = false) String code,
      @RequestParam(required = false) String state,
      HttpServletRequest servletRequest) {
    String redirect =
        accountSecurityService.wechatCallbackRedirect(
            code, state, ClientRequests.of(servletRequest));
    return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(redirect)).build();
  }
}
