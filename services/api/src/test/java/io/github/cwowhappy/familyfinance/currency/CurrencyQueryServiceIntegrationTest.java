package io.github.cwowhappy.familyfinance.currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.currency.application.CurrencyQueryService;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 币种小数位的只读查询（决策 12：不在 bookkeeping 里写死，按代码查 {@code currencies} 表）。 见 test-cases/记账.md 的 TXN-U10（“金额
 * 1.005”那一行的小数位）； V0005 预置了人民币一行，表里没有的代码是程序上的错误，抛 {@code IllegalStateException}。
 */
@IntegrationTest
class CurrencyQueryServiceIntegrationTest extends AbstractIntegrationTest {

  @Autowired private CurrencyQueryService currencyQueryService;

  @Test
  @DisplayName("按代码取币种的小数位：人民币是 2")
  void decimalsOfCnyIsTwo() {
    assertThat(currencyQueryService.decimalsOf("CNY")).isEqualTo(2);
  }

  @Test
  @DisplayName("代码不在表里时抛 IllegalStateException（程序上的错误，不是业务错误）")
  void unknownCodeFailsFast() {
    assertThatThrownBy(() -> currencyQueryService.decimalsOf("ZZZ"))
        .isInstanceOf(IllegalStateException.class);
  }
}
