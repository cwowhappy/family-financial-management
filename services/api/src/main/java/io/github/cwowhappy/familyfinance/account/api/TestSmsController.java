package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.account.application.SentSmsCodes;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 测试专用的取码接口（决策 08，设计 2.4 节）：替身网关装配时它就在生产代码里，端到端和集成测试靠它取验证码。 只在 {@code app.sms.provider=fixed}
 * 时装配——{@code aliyun} 下这个类不注册，路径 404，真实环境暴露不了验证码。
 *
 * <p>它是主代码里真实的接口、不是 {@code @Hidden} 的测试夹具（契约清单里有它），但不在公开路径清单里： 照主过滤链要登录（设计 2.4、2.6 节）。依赖的是应用层的
 * {@link SentSmsCodes} 端口，不碰基础设施层。
 */
@RestController
@ConditionalOnProperty(name = "app.sms.provider", havingValue = "fixed")
public class TestSmsController {

  /** 取码的路径：契约清单和测试豁免都精确指到它（设计 2.4 节）。 */
  public static final String PATH = "/api/v1/test/sms/latest-code";

  /** 查询参数收两种形式：11 位或 +86 开头的 E.164，服务端规范化成 E.164 再查。 */
  private static final String PHONE_QUERY_FORMAT = "(\\+86)?1[3-9]\\d{9}";

  private final SentSmsCodes sentSmsCodes;

  public TestSmsController(SentSmsCodes sentSmsCodes) {
    this.sentSmsCodes = sentSmsCodes;
  }

  /**
   * 最近发出的一条验证码：200 带 {@code {"code":"123456"}}；没发过 404（统一格式的错误响应， {@code NOT_FOUND}）。手机号 11
   * 位按国内号码、+86 形式按 E.164，服务端规范化成 E.164 再查——{@code @Pattern} 已保证只有这两种形式， 补上国家码就是规范形式。这里用字符串拼、不经
   * {@code PhoneNumber}：接口层不碰领域模型 （{@code ArchitectureRules} 的放行名单上没有值对象）， 值对象只在应用层之内用。
   */
  // 错误响应的声明收口到这一条（F-003 遗留 6 的另一半；F-006 的九条新接口至此口径一致）。
  // 成功的 200 也要显式声明：springdoc 一旦见到 @ApiResponses 就不再输出推断的 200，不写它成功响应就从契约里消失
  @ApiResponses({
    @ApiResponse(
        responseCode = "200",
        description = "OK",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = LatestCodeResponse.class))),
    @ApiResponse(
        responseCode = "422",
        description = "VALIDATION_FAILED（phone 的 NOT_BLANK、INVALID_FORMAT）",
        content =
            @Content(
                mediaType = "application/json",
                schema = @Schema(implementation = ErrorResponse.class)))
  })
  @GetMapping(PATH)
  public LatestCodeResponse latestCode(
      @RequestParam("phone")
          @NotBlank(message = "手机号不能为空")
          @Pattern(regexp = PHONE_QUERY_FORMAT, message = "请输入正确的手机号")
          String phone) {
    String e164 = phone.startsWith("+86") ? phone : "+86" + phone;
    return sentSmsCodes
        .latest(e164)
        .map(LatestCodeResponse::new)
        .orElseThrow(() -> new DomainException(GlobalErrorCode.NOT_FOUND, "这个手机号最近没有发出的验证码"));
  }

  /** 响应：验证码只在替身装配时从这里出现（不进日志）。 */
  public record LatestCodeResponse(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String code) {}
}
