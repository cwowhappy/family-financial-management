package io.github.cwowhappy.familyfinance.currency.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.currency.domain.Currency;
import io.github.cwowhappy.familyfinance.currency.domain.CurrencyRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 币种仓储的实现。具体的技术（Spring Data JPA）只出现在这里；字典由迁移预置，只读，没有保存的方法（设计 1.2.1 节）。 */
@Repository
class CurrencyRepositoryImpl implements CurrencyRepository {

  private final JpaCurrencies jpa;

  CurrencyRepositoryImpl(JpaCurrencies jpa) {
    this.jpa = jpa;
  }

  @Override
  public Optional<Currency> findByCode(String code) {
    return jpa.findByCode(code);
  }

  @Override
  public List<Currency> findAll() {
    return jpa.findAllByOrderByCodeAsc();
  }
}
