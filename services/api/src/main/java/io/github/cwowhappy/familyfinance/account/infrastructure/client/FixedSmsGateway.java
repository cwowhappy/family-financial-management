package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import io.github.cwowhappy.familyfinance.account.application.SentSmsCodes;
import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.account.domain.SmsGateway;
import io.github.cwowhappy.familyfinance.account.domain.exception.SmsDeliveryException;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 短信的替身网关（决策 08，设计 1.4、5.3 节）：把最近发出的验证码按手机号的 E.164 留在进程内存里， 给集成测试和端到端经测试取码接口（{@code
 * TestSmsController}）取码用。本机和测试环境的缺省装配；不访问任何外部地址。
 *
 * <p>表最多 {@link #MAX_TRACKED_NUMBERS} 个号码，满了淘汰最早发出的（照 {@code InProcessRateLimiter} 的上限思路），
 * 同一个号码再发覆盖旧值；进程重启就清空——替身不持久，验证码本来 5 分钟就过期，替身丢码的后果只是重发一条。 它同时实现 {@link SmsGateway} 和 {@link
 * SentSmsCodes}：{@code SmsConfig} 在 fixed 下把同一个实例注册成两个 bean。
 */
public class FixedSmsGateway implements SmsGateway, SentSmsCodes {

  private static final Logger log = LoggerFactory.getLogger(FixedSmsGateway.class);

  /** 表的上限：最多记这么多个号码，满了淘汰最早发出的（设计 1.4 节）。 */
  public static final int MAX_TRACKED_NUMBERS = 1000;

  /**
   * 每个号码最近发出的验证码，键是 E.164 的规范形式。并发结构是为 {@link #latest} 的无锁读保留的（写路径包在监视器里， {@code ConcurrentHashMap}
   * 的单键读写对它安全）；次序表和 {@link #codes} 同进同出，也拿它当监视器。
   */
  private final ConcurrentHashMap<String, String> codes = new ConcurrentHashMap<>();

  /** 发出的次序：最早发出的号码在最前面，淘汰时先删它（覆盖旧值不改变次序）。只在监视器里访问。 */
  private final ArrayDeque<String> insertionOrder = new ArrayDeque<>();

  /** 只给测试用的一次性开关（设计 1.4 节）：下一次 send 按失败处理，集成测试经 @Autowired 打开它。 */
  private final AtomicBoolean failNext = new AtomicBoolean(false);

  @Override
  public void send(PhoneNumber to, String code) {
    if (failNext.compareAndSet(true, false)) {
      // WARN 不打验证码的值（全局约束的“安全”一段）；号码走 PhoneNumber 的掩码
      log.warn("替身网关按测试开关的要求把这一次发送当失败处理（号码 {}）", to);
      throw new SmsDeliveryException();
    }
    String e164 = to.value();
    // 判断新号、记次序、满载淘汰、写入是一段：并发下交错会让映射里有、次序表里没有的键永远淘汰不掉
    // （照 InProcessRateLimiter 把这一段全部包在监视器里）
    synchronized (codes) {
      if (codes.putIfAbsent(e164, code) == null) {
        insertionOrder.addLast(e164);
        while (codes.size() > MAX_TRACKED_NUMBERS) {
          String oldest = insertionOrder.pollFirst();
          if (oldest == null) {
            break;
          }
          codes.remove(oldest);
        }
      } else {
        // 同一个号码再发覆盖旧值（次序不变：它还是最早发出的那个）
        codes.put(e164, code);
      }
    }
  }

  /** 开启一次性开关：下一次 {@code send} 抛 {@link SmsDeliveryException}，之后恢复。 */
  public void failNextSend() {
    failNext.set(true);
  }

  /** 单键的原子读，不用进监视器（写路径在监视器里，Map 的单键读对它安全）。 */
  @Override
  public Optional<String> latest(String e164) {
    return Optional.ofNullable(codes.get(e164));
  }
}
