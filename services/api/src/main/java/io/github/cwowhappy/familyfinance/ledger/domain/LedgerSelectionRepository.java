package io.github.cwowhappy.familyfinance.ledger.domain;

import java.util.Optional;
import java.util.UUID;

/** 用户当前选中的账本的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。 */
public interface LedgerSelectionRepository {

  /**
   * 保存：没保存过的插入，已经保存过的更新。
   *
   * <p>返回受管实例。更新时返回的是受管副本而不是传入的实例，调用方后续的读取应基于返回值。
   */
  LedgerSelection save(LedgerSelection selection);

  /** 用户记下的选择：每个用户最多一行（决策 05），没记下时是空。 */
  Optional<LedgerSelection> findByUserId(UUID userId);
}
