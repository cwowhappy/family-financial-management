package io.github.cwowhappy.familyfinance.family.api;

import io.github.cwowhappy.familyfinance.family.application.InvitationService;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationAcceptRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationAcceptResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationCheckResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationCodeRequest;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 邀请的查看和接受（FS-ACC-04，设计 2.2 节）：邀请码在请求体里传，不放在路径或查询参数里—— 请求日志记路径，邀请码不该进日志（设计 2.2 节）。 生成的和查看有效的在
 * {@link FamilyController}。
 *
 * <p>已登录就能调（设计 2.7 节）：凭邀请码找到邀请，邀请带着家庭；接受时锁的是那个家庭的行， 成员关系只能加到邀请所属的家庭。两个接口都过限流（{@code
 * RateLimitFilter}，决策 13： 按客户端地址每分钟 {@code app.security.rate-limit.join-per-minute} 次，共用一个限流器，超了
 * 429 {@code RATE_LIMITED} 带 {@code Retry-After}）。 错误码照设计 2.2 节；接受成功之后当前账本已经是家庭账本。写接口不要求 {@code
 * Idempotency-Key}： 重复提交的结果是幂等的或者是一个明确的错误（已使用的码是 {@code ACC_INVITATION_INVALID}）。
 */
@RestController
public class InvitationController {

  /** 邀请的集合（设计 2.2 节）。 */
  public static final String PATH_INVITATIONS = "/api/v1/invitations";

  /** 校验邀请：查看家庭名称和可绑定的档案，不改动任何数据。 */
  public static final String PATH_CHECK = PATH_INVITATIONS + "/check";

  /** 接受邀请：凭码加入家庭、绑定或新建档案。 */
  public static final String PATH_ACCEPT = PATH_INVITATIONS + "/accept";

  private final InvitationService invitationService;

  public InvitationController(InvitationService invitationService) {
    this.invitationService = invitationService;
  }

  /**
   * 校验邀请（FS-ACC-04 处理逻辑第 5、6 步，INV-I14 到 I20）：按设计的次序判，都不通过时只给错误码， 不返回家庭名称（设计 2.2 节：防止拿它当猜码的探针）。
   * 不改任何数据（INV-I20）。
   *
   * @param current 当前的用户
   * @param request 请求（邀请码）
   * @return 家庭名称、有效期至、未绑定的档案
   */
  @Operation(operationId = "checkInvitation")
  @PostMapping(value = PATH_CHECK, consumes = MediaType.APPLICATION_JSON_VALUE)
  public InvitationCheckResponse check(
      CurrentUser current, @Valid @RequestBody InvitationCodeRequest request) {
    return invitationService.check(current.userId(), request.code());
  }

  /**
   * 接受邀请（FS-ACC-04 处理逻辑第 6 到 8 步，INV-I22 到 I30）：check 的三项在家庭的行锁下再判一遍； 档案二选一；接受成功后当前账本已经切到家庭账本。
   *
   * @param current 当前的用户
   * @param request 请求（邀请码、二选一的档案）
   * @param servletRequest 客户端的信息从这里读（审计用）
   * @return 家庭和家庭账本的标识
   */
  @Operation(operationId = "acceptInvitation")
  @PostMapping(value = PATH_ACCEPT, consumes = MediaType.APPLICATION_JSON_VALUE)
  public InvitationAcceptResponse accept(
      CurrentUser current,
      @Valid @RequestBody InvitationAcceptRequest request,
      HttpServletRequest servletRequest) {
    return invitationService.accept(current.userId(), request, ClientRequests.of(servletRequest));
  }
}
