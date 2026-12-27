package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 资金账户的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。
 *
 * <p>每个查询都带账本的标识：账户只在自己账本的路径下可见（GR-05、GR-03，账本的隔离）。
 */
public interface AccountRepository {

  /** 保存：没保存过的插入（persist），保存过的更新（merge）。返回受管实例。 */
  Account save(Account account);

  /** 按账本和标识读一个账户：账户不在这一账本里时为空（设计 2.5 节，不越界）。 */
  Optional<Account> findById(UUID ledgerId, UUID accountId);

  /** 一个账本的账户，按 sort_order、created_at 排；includeArchived 为假时只取正常的。 */
  List<Account> findAllByLedgerId(UUID ledgerId, boolean includeArchived);
}
