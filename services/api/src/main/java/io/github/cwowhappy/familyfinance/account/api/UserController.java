package io.github.cwowhappy.familyfinance.account.api;

import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrentLedgerResponse;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录账号的接口（设计 2.2 节）。这个任务先有“记住当前选中的账本”一个接口， 自己的资料和改密码随 Task 11 加。
 *
 * <p>选中的账本归 {@code ledger} 模块管：这里只把当前用户的标识和请求体里的账本标识 交给那个模块的应用服务（模块之间只调用对方应用层，代码规范 3.4）。
 */
@RestController
public class UserController {

  /** 记住当前选中的账本（FS-ACC-07 第 2 步）。 */
  public static final String PATH_CURRENT_LEDGER = "/api/v1/users/me/current-ledger";

  private final LedgerSelectionService ledgerSelectionService;

  public UserController(LedgerSelectionService ledgerSelectionService) {
    this.ledgerSelectionService = ledgerSelectionService;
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
