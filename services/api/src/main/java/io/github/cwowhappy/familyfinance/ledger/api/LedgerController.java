package io.github.cwowhappy.familyfinance.ledger.api;

import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerListResponse;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import java.util.Optional;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账本的接口（设计 2.2 节）。这个 feature 只有列表和详情两个读取的接口—— 首版不能新建、修改、删除账本，没有的方法是 405（FS-ACC-07 异常第 2 条）。
 *
 * <p>权限的校验在用例层再判一次（安全设计 4.2 节）：列表只查自己能访问的账本， 详情经 {@code LedgerService.getLedgerFor}
 * 判过权限再取，不存在和无权访问都是同一个 403（GR-02、GR-03）。
 */
@RestController
public class LedgerController {

  /** 账本的列表。 */
  public static final String PATH_LEDGERS = "/api/v1/ledgers";

  /** 账本的详情。 */
  public static final String PATH_LEDGER = PATH_LEDGERS + "/{ledgerId}";

  private final LedgerService ledgerService;

  private final LedgerSelectionService ledgerSelectionService;

  public LedgerController(
      LedgerService ledgerService, LedgerSelectionService ledgerSelectionService) {
    this.ledgerService = ledgerService;
    this.ledgerSelectionService = ledgerSelectionService;
  }

  /**
   * 能访问的账本（FS-ACC-07 第 1 步；设计 2.4 节）：items 是自己的账本加上家庭账本， currentLedgerId 是记住的选择——没记下或记下的访问不了时是个人账本；
   * fellBackToPersonal 是“记下的账本访问不了、这次返回的是个人账本”（决策 09），前端据此提示一次。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的，参数解析器按类型取）
   * @return 账本的列表
   */
  @GetMapping(PATH_LEDGERS)
  public LedgerListResponse list(CurrentUser current) {
    Optional<UUID> remembered = ledgerSelectionService.remembered(current.userId());
    UUID currentLedgerId = ledgerSelectionService.current(current.userId());
    boolean fellBackToPersonal =
        remembered.isPresent() && !remembered.get().equals(currentLedgerId);
    return new LedgerListResponse(
        currentLedgerId, ledgerService.listAccessibleLedgers(current.userId()), fellBackToPersonal);
  }

  /**
   * 账本的详情：判权限和取账本由应用服务一次完成（GR-02、GR-03；接口设计 4.3 节）， 不存在和无权访问都是同一个 403。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取（接口设计 2.1 节第 3 条）
   * @return 账本
   */
  @GetMapping(PATH_LEDGER)
  public LedgerResponse detail(CurrentUser current, @PathVariable UUID ledgerId) {
    return ledgerService.getLedgerFor(current.userId(), ledgerId);
  }
}
