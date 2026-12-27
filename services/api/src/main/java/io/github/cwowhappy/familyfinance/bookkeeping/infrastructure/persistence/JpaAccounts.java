package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaAccounts extends JpaRepository<Account, UUID> {

  /** 按账本和标识读一个账户：不在这一账本里时为空（账本的隔离，设计 2.5 节）。 */
  Optional<Account> findByIdAndLedgerId(UUID id, UUID ledgerId);

  /** 一个账本的全部账户，按排序、创建时间排（设计 2.1 节列表的顺序）。 */
  List<Account> findByLedgerIdOrderBySortOrderAscCreatedAtAsc(UUID ledgerId);

  /** 一个账本里指定状态的账户，按排序、创建时间排（includeArchived 为假时只取正常的）。 */
  List<Account> findByLedgerIdAndStatusOrderBySortOrderAscCreatedAtAsc(
      UUID ledgerId, AccountStatus status);
}
