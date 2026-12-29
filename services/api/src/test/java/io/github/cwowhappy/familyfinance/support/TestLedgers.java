package io.github.cwowhappy.familyfinance.support;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 测试用的账本设置夹具：经 {@link LedgerRepository} 读出账本聚合、调聚合的 {@code changeSettings}、保存回去——不走接口 （账本设置的接口到
 * F-005 的账本设置任务才有）。给需要“启用了外币的账本”的集成用例（BAL-I05 的 422 分支、FX-I02 起、TRF-I02 起）
 * 在前置条件里造账本；传入的清单整体替换现有的启用清单，里面必须有账本的本位币（聚合会拦缺本位币的清单）。
 */
@Component
public class TestLedgers {

  private final LedgerRepository ledgers;

  private final Clock clock;

  TestLedgers(LedgerRepository ledgers, Clock clock) {
    this.ledgers = ledgers;
    this.clock = clock;
  }

  /** 给账本启用给定的币种：传入的清单里要有账本的本位币，聚合拦缺本位币的清单。 */
  public void enableCurrencies(UUID ledgerId, String... codes) {
    Objects.requireNonNull(codes, "启用的币种不能为空");
    Ledger ledger =
        ledgers
            .findById(ledgerId)
            .orElseThrow(() -> new IllegalStateException("夹具要用的账本不存在：" + ledgerId));
    ledger.changeSettings(new LinkedHashSet<>(List.of(codes)), Instant.now(clock));
    ledgers.save(ledger);
  }
}
