package io.github.cwowhappy.familyfinance.currency.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 汇率仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>{@code upsert} 用编程式的事务模板（照 {@code TransactionRepositoryImpl.save} 的先例）： 每日任务没有外层事务（代码规范 3.8 第
 * 4 条，出网不在事务里）， 集成测试和运维脚本也没有； 有外层事务时加入它。
 */
@Repository
class ExchangeRateRepositoryImpl implements ExchangeRateRepository {

  private final JpaExchangeRates jpa;

  private final TransactionTemplate transactions;

  ExchangeRateRepositoryImpl(JpaExchangeRates jpa, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.transactions = transactions;
  }

  @Override
  public Optional<ExchangeRate> findLatestAtOrBefore(String source, String target, LocalDate date) {
    return jpa.findLatestAtOrBefore(source, target, date);
  }

  @Override
  public void upsert(ExchangeRate rate) {
    transactions.executeWithoutResult(status ->
        jpa.upsert(
            rate.getId(),
            rate.getSourceCurrency(),
            rate.getTargetCurrency(),
            rate.getRateDate(),
            rate.getRate(),
            rate.getSource(),
            rate.getCreatedAt(),
            rate.getUpdatedAt()));
  }
}
