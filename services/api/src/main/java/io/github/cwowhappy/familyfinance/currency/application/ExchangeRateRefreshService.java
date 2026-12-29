package io.github.cwowhappy.familyfinance.currency.application;

import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRate;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateGateway;
import io.github.cwowhappy.familyfinance.currency.domain.ExchangeRateRepository;
import io.github.cwowhappy.familyfinance.currency.domain.GatewayRate;
import io.github.cwowhappy.familyfinance.currency.domain.service.ExchangeRateMath;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import org.springframework.stereotype.Service;

/**
 * 汇率的更新（设计 1.2.5 节）：经网关取一个区间，把返回的每一天逐日 {@code upsert} 进汇率表。 每日任务（5.1 节）和账本启用新币种时的当场补拉（1.3
 * 节）都走它；迟发布的汇率和上一次失败的日子由“区间”补上（决策 02）。
 *
 * <p><strong>没有 {@code @Transactional}</strong>（代码规范 3.8 第 4 条）：出网（{@code gateway.fetch}）不在事务里； 每一次
 * {@code upsert} 由仓储自己开事务（或加入外层事务）。写入的值是发布值经 {@link ExchangeRateMath#round} 舍到最多 6 位小数（“最多 6
 * 位小数”唯一的保证层，需求第 40 条）。 网关抛的 {@code ExchangeRateGatewayException} 和写入中途的失败都原样往外抛，由每日任务记日志——
 * 已经写进去的行留着，同键覆盖，下一轮补齐。
 */
@Service
public class ExchangeRateRefreshService {

  private final ExchangeRateGateway gateway;

  private final ExchangeRateRepository rates;

  private final Clock clock;

  public ExchangeRateRefreshService(
      ExchangeRateGateway gateway, ExchangeRateRepository rates, Clock clock) {
    this.gateway = gateway;
    this.rates = rates;
    this.clock = clock;
  }

  /** 取一个区间并逐日写入：base 是源币种，按“base=源币种&quotes=在用的各个本位币”分组请求（决策 01）。 */
  public void refresh(LocalDate from, LocalDate to, String base, Collection<String> quotes) {
    if (quotes.isEmpty()) {
      return;
    }
    // 网关返回按日期升序（哪天没有发布的行就没有那天的行）；逐日 upsert，同键覆盖
    Instant now = Instant.now(clock);
    for (GatewayRate row : gateway.fetch(from, to, base, quotes)) {
      rates.upsert(
          ExchangeRate.of(
              UuidV7Generator.next(now),
              row.base(),
              row.quote(),
              row.date(),
              ExchangeRateMath.round(row.rate()),
              now));
    }
  }
}
