package io.github.cwowhappy.familyfinance.ledger.api;

import io.github.cwowhappy.familyfinance.ledger.application.LedgerSettingsService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.ChangeLedgerSettingsRequest;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账本设置的接口（F-005 设计 2.2 节）：改启用的币种（整体替换）——个人账本所有者、家庭账本管理员可改， 成员和别的用户 403（权限的判定在 {@code
 * LedgerAccessService}，统一判、不区分原因）。 路径照接口设计 2.1 节：设置是账本自身的属性，用 {@code settings} 子路径。
 *
 * <p>写接口不要求 {@code Idempotency-Key}（设置不改资金，照 F-004 家庭写接口的先例）、不限流； 跨站、必须先改密码的过滤照旧拦（安全过滤链对写接口统一生效）。
 * 客户端的信息由 Controller 读出来包成 {@link ClientRequests} 交给应用服务（审计用，照 {@code FamilyController} 的做法）。
 */
@RestController
public class LedgerSettingsController {

  /** 账本设置的子资源（账本标识在路径里，接口设计 2.1 节）。 */
  public static final String PATH_LEDGER_SETTINGS = "/api/v1/ledgers/{ledgerId}/settings";

  private final LedgerSettingsService settingsService;

  public LedgerSettingsController(LedgerSettingsService settingsService) {
    this.settingsService = settingsService;
  }

  /**
   * 改账本设置（FS-SET-01，需求第 3、10、46 条）：启用的币种整体替换，请求体没有本位币、名称、图标的字段。 200 回保存后的账本（含按代码字典序排好的启用清单，设计 2.5
   * 节）；业务规则不满足是 422 的 {@code SET_} 错误码。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param request 请求
   * @param servletRequest 客户端的信息从这里读（审计用）
   * @return 保存后的账本
   */
  @Operation(operationId = "updateLedgerSettings")
  @ApiResponse(responseCode = "200", description = "保存后的账本")
  @PutMapping(value = PATH_LEDGER_SETTINGS, consumes = MediaType.APPLICATION_JSON_VALUE)
  public LedgerResponse changeSettings(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @Valid @RequestBody ChangeLedgerSettingsRequest request,
      HttpServletRequest servletRequest) {
    return settingsService.changeSettings(
        current.userId(), ledgerId, request, ClientRequests.of(servletRequest));
  }
}
