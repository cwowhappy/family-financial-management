package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategorySetupService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 账本的应用服务：创建个人账本、按标识读、列出某人的账本。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）。读取的方法不判权限——涉及账本的请求 先经过 {@link LedgerAccessService}
 * 的统一校验（GR-02、GR-03），由调用方负责先校验再读。
 */
@Service
public class LedgerService {

  private final LedgerRepository ledgers;

  private final CategorySetupService categorySetup;

  private final UuidV7Generator idGenerator;

  public LedgerService(
      LedgerRepository ledgers, CategorySetupService categorySetup, UuidV7Generator idGenerator) {
    this.ledgers = ledgers;
    this.categorySetup = categorySetup;
    this.idGenerator = idGenerator;
  }

  /**
   * 注册成功时建个人账本（FS-ACC-02 第 1 步，ACC-R03）：名称、图标、币种这些默认值由聚合负责， 创建人是本人；预置分类的复制在同一个事务里（BR-09，设计 1.4
   * 节），要么都成功要么都不发生。
   *
   * @param ownerUserId 归属的用户，注册的用户自己
   * @param now 创建的时刻
   * @return 建好的账本
   */
  @Transactional
  public LedgerResponse createPersonalLedger(UUID ownerUserId, Instant now) {
    Ledger ledger =
        Ledger.createPersonal(
            idGenerator.next(), idGenerator.next(), ownerUserId, ownerUserId, now);
    Ledger saved = ledgers.save(ledger);
    categorySetup.copyPresetCategories(saved.getId(), now);
    return LedgerResponse.of(saved);
  }

  /**
   * 按标识读账本（设计 2.2 节的账本详情）。不判权限：调用方先过 {@link LedgerAccessService#requireAccess}，走到这里说明访问已通过，账本一定存在。
   *
   * @param ledgerId 账本的标识
   * @return 账本
   */
  @Transactional(readOnly = true)
  public LedgerResponse getLedger(UUID ledgerId) {
    return ledgers
        .findById(ledgerId)
        .map(LedgerResponse::of)
        .orElseThrow(() -> new IllegalStateException("账本不存在：" + ledgerId));
  }

  /**
   * 这个人的账本（设计 2.2 节的账本列表）：只取状态正常的（BR-02 的删除不改名单额的语义）。 顺序稳定（接口设计 3.6 第 6 条）：创建时间早的在前，同时创建的按标识。
   *
   * @param ownerUserId 归属的用户
   * @return 账本的列表
   */
  @Transactional(readOnly = true)
  public List<LedgerResponse> listOwnedLedgers(UUID ownerUserId) {
    return ledgers.findByOwnerUserId(ownerUserId).stream()
        .map(LedgerResponse::of)
        .sorted(Comparator.comparing(LedgerResponse::createdAt).thenComparing(LedgerResponse::id))
        .toList();
  }
}
