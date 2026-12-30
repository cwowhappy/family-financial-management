package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.PasswordResetService;
import io.github.cwowhappy.familyfinance.account.application.dto.EmptyResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetCodeRequest;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetCodeResponse;
import io.github.cwowhappy.familyfinance.account.application.dto.PasswordResetSubmitRequest;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 找回密码的两个公开接口（F-006 设计 2.1 节）：发验证码和提交重置。没登录放行（公开路径，{@code SecurityConfig} 的 permitAll），
 * 处在“必须先改密码”状态的用户照旧被 {@code PasswordChangeRequiredFilter} 拦成 403（放行清单不含它们）； 都是 POST，受同源校验（{@code
 * SameOriginRequestFilter} 只查改状态方法，现状如此）。
 *
 * <p>防枚举的口径见设计 1.5、2.1 节：发码对“用户名不存在/格式不合法/没绑定”统一 {@code phoneMasked = null}（正常分支，200）；
 * 提交的口令规则在查用户之前，用户名不存在统一 {@code ACC_VERIFICATION_CODE_INVALID}。 编排 {@code PasswordResetService}
 * 不在事务里（口令的散列、短信的发送在事务外，代码规范 3.8 第 4 条）。 这两条接口不改资金，不要求 {@code Idempotency-Key}（重复提交要么幂等、要么是明确的错误，照
 * {@code AuthController} 对公开接口的既有注释口径）。
 */
@RestController
public class PasswordResetController {

  /** 发找回验证码（公开）。 */
  public static final String PATH_CODE = "/api/v1/auth/password-reset/code";

  /** 提交重置（公开）。 */
  public static final String PATH_RESET = "/api/v1/auth/password-reset";

  private final PasswordResetService passwordResetService;

  public PasswordResetController(PasswordResetService passwordResetService) {
    this.passwordResetService = passwordResetService;
  }

  /**
   * 发找回验证码（需求第 26、27 条）：已绑定的账号响应掩码号码（验证码只发到绑定的号码，请求体里没有号码可改）， 用户名不存在、格式不合法或没绑定统一 {@code phoneMasked
   * = null}——不让未登录的人试出哪些用户名存在。
   *
   * @param request 要找回的用户名
   * @param servletRequest 客户端的信息从这里读
   * @return 掩码号码（可空，null 是正常分支）
   */
  // 错误响应的声明照设计 2.1 节的错误列（F-003 遗留 6 的另一半）。
  // 成功的 2xx 也要显式声明：springdoc 一旦见到 @ApiResponses 就不再输出推断的 200，不写它成功响应就从契约里消失
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = PasswordResetCodeResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description = "ACC_SMS_TOO_FREQUENT、ACC_SMS_DAILY_LIMIT_REACHED、ACC_SMS_SEND_FAILED",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    // 429 的正文也是统一的错误 JSON（RestApiErrorWriter 写出）
    @ApiResponse(
        responseCode = "429",
        description = "按客户端地址每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_CODE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public PasswordResetCodeResponse sendCode(
      @Valid @RequestBody PasswordResetCodeRequest request, HttpServletRequest servletRequest) {
    return passwordResetService.sendResetCode(request, ClientRequests.of(servletRequest));
  }

  /**
   * 提交重置（需求第 30、31 条）：成功 200 的空对象（照退出登录的响应）；不自动登录、不发 Cookie，
   * 全部会话失效，“必须先改密码”的标记清掉。口令规则和验证码的错误是统一的错误响应（设计 2.1 节）。
   *
   * @param request 用户名、验证码和新口令
   * @param servletRequest 客户端的信息从这里读
   * @return 空对象
   */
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
            "VALIDATION_FAILED（username、code 的 NOT_BLANK，code 的格式，newPassword 的 NOT_BLANK 与宽松上限）、"
                + "ACC_PASSWORD_WEAK、ACC_PASSWORD_EQUALS_USERNAME、ACC_VERIFICATION_CODE_INVALID、"
                + "ACC_VERIFICATION_CODE_REVOKED",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class))),
    @ApiResponse(
        responseCode = "429",
        description = "按客户端地址每分钟限流（设计 5.6 节）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @PostMapping(value = PATH_RESET, consumes = MediaType.APPLICATION_JSON_VALUE)
  public EmptyResponse submit(
      @Valid @RequestBody PasswordResetSubmitRequest request, HttpServletRequest servletRequest) {
    passwordResetService.resetPassword(request, ClientRequests.of(servletRequest));
    return new EmptyResponse();
  }
}
