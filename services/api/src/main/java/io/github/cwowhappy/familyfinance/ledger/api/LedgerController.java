package io.github.cwowhappy.familyfinance.ledger.api;

import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerListResponse;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 账本的接口（设计 2.2 节）。这个 feature 只有列表和详情两个读取的接口—— 首版不能新建、修改、删除账本，没有的方法是 405（FS-ACC-07 异常第 2 条）。
 *
 * <p>权限的校验在用例层再判一次（安全设计 4.2 节）：列表只查自己的账本， 详情先过 {@link LedgerAccessService} 的统一校验，不存在和无权访问都是同一个
 * 403（GR-02、GR-03）。
 */
@RestController
public class LedgerController {

  /** 账本的列表。 */
  public static final String PATH_LEDGERS = "/api/v1/ledgers";

  /** 账本的详情。 */
  public static final String PATH_LEDGER = PATH_LEDGERS + "/{ledgerId}";

  private final LedgerService ledgerService;

  private final LedgerSelectionService ledgerSelectionService;

  private final LedgerAccessService ledgerAccessService;

  public LedgerController(
      LedgerService ledgerService,
      LedgerSelectionService ledgerSelectionService,
      LedgerAccessService ledgerAccessService) {
    this.ledgerService = ledgerService;
    this.ledgerSelectionService = ledgerSelectionService;
    this.ledgerAccessService = ledgerAccessService;
  }

  /**
   * 自己的账本（FS-ACC-07 第 1 步）：items 是自己的账本，currentLedgerId 是记住的选择—— 没记下或记下的访问不了时是个人账本。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的，参数解析器按类型取）
   * @return 账本的列表
   */
  @GetMapping(PATH_LEDGERS)
  public LedgerListResponse list(CurrentUser current) {
    return new LedgerListResponse(
        ledgerSelectionService.current(current.userId()),
        ledgerService.listOwnedLedgers(current.userId()));
  }

  /**
   * 账本的详情：先过统一的访问校验（GR-02、GR-03；接口设计 4.3 节），通过之后才读。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取（接口设计 2.1 节第 3 条）
   * @return 账本
   */
  @GetMapping(PATH_LEDGER)
  public LedgerResponse detail(CurrentUser current, @PathVariable UUID ledgerId) {
    ledgerAccessService.requireRead(current.userId(), ledgerId);
    return ledgerService.getLedger(ledgerId);
  }
}
