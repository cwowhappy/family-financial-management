package io.github.cwowhappy.familyfinance.currency.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.currency.domain.Currency;
import io.github.cwowhappy.familyfinance.currency.domain.CurrencyRepository;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/** 币种仓储的实现。具体的技术（Spring Data JPA）只出现在这里；只读，没有保存的方法（设计 1.1 节）。 */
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
}
