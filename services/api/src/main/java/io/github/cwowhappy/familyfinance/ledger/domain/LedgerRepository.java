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
   * 全部状态正常的账本，启用的币种跟着回来（设计 1.2.5 节）：汇率端口 {@code ActiveLedgerCurrenciesQuery} 的实现要用——
   * 它在只读事务里读完就返回，不带回来启用的币种的话一读集合就抛 {@code LazyInitializationException}（ {@code open-in-view:
   * false}）。
   */
  List<Ledger> findAllActive();
}
