package io.github.cwowhappy.familyfinance.ledger.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.ledger.domain.EnabledCurrency;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data 的接口：启用的币种是账本聚合的从表，行随聚合经级联保存和更新（{@code Ledger} 上的 {@code CascadeType.ALL}），
 * 这里只作为它自己的数据访问入口（任务 8 之后的批量改动和 F-005 会用到）。
 */
interface JpaEnabledCurrencies extends JpaRepository<EnabledCurrency, UUID> {}
