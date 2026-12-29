package io.github.cwowhappy.familyfinance.ledger.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 账本的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface LedgerRepository {

  /**
   * 保存聚合：没保存过的插入，已经保存过的更新。
   *
   * <p>返回受管实例。更新时返回的是受管副本而不是传入的实例，调用方后续的修改应基于返回值继续。
   */
  Ledger save(Ledger ledger);

  /** 按标识查询，启用的币种跟着回来。 */
  Optional<Ledger> findById(UUID id);

  /** 用户自己的账本：只取状态正常的（设计 2.2 节的账本列表）。 */
  List<Ledger> findByOwnerUserId(UUID ownerUserId);

  /** 家庭自己的账本：只取状态正常的（设计 1.4 节；一个家庭最多一本正常的家庭账本，BR-02）。 */
  Optional<Ledger> findByFamilyId(UUID familyId);

  /**
   * 锁住并取回账本（设计 1.6 节）：悲观写锁（这个版本发到 PostgreSQL 的是“for no key update”， 挡得住同一行的并发修改），账本行的排它锁只有这一种——
   * 交易、账户的写路径不加账本行的锁（决策 08 已作废，共享锁随之撤掉）。
   *
   * <p>只在 {@code LedgerSettingsService.changeSettings}、{@code LedgerService.renameFamilyLedger}
   * 两处调用， 都在事务里、都在各自事务的最前段拿（设计 1.6 节：锁都在事务最前段、次序一致，无死锁环）。锁在事务结束才放开，所以这里不包事务。
   */
  Optional<Ledger> findForUpdate(UUID id);

  /**
   * 全部状态正常的账本，启用的币种跟着回来（设计 1.2.5 节）：汇率端口 {@code ActiveLedgerCurrenciesQuery} 的实现要用——
   * 它在只读事务里读完就返回，不带回来启用的币种的话一读集合就抛 {@code LazyInitializationException}（ {@code open-in-view:
   * false}）。
   */
  List<Ledger> findAllActive();
}
