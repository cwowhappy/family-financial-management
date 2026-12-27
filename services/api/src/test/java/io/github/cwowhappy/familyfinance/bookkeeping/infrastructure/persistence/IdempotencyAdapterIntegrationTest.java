package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.StoredResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 幂等键适配器 {@code JdbcIdempotencyAdapter} 的并发行为和读写链路。主用例是 TXN-D08（设计 1.4 节第 1 步， 决策 05）：事务一的 {@code
 * INSERT … ON CONFLICT DO NOTHING} 未提交时，事务二在另一个线程、另一个事务里
 * 占同一个键被挡住，事务一提交后它才返回假、并且同一个事务里读得到事务一写的行；事务一回滚时它插入成功。
 *
 * <p>适配器不在方法里自己开事务：键的行和业务在同一个事务里提交或回滚（设计 1.4 节第 1、3 步）， 所以测试用 {@code TransactionTemplate}
 * 把调用包在事务里。另加 jsonb 读回、无事务调用、 {@code deleteOlderThan} 和查不到键的几条实际行为。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class IdempotencyAdapterIntegrationTest extends AbstractIntegrationTest {

  @Autowired private IdempotencyGateway gateway;

  @Autowired private TransactionTemplate transactions;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 等被挡住的会话出现的上限：很慢的运行器上事务二从提交任务到走到锁等待可能要一会儿，放宽一些只会在真出问题时多等，不会放过问题。 */
  private static final long BLOCKED_SESSION_TIMEOUT_SECONDS = 10;

  /** 轮询 pg_stat_activity 的间隔。 */
  private static final long BLOCKED_SESSION_POLL_MILLIS = 50;

  @Test
  @DisplayName("事务一占键未提交，事务二在另一个线程被挡住，事务一提交后才返回假并读得到那一行（TXN-D08）")
  void reservationBlocksSecondTransactionUntilFirstCommits() throws Exception {
    UUID userId = newUser();
    String key = "k1-" + randomSuffix();
    String fingerprint = "指纹一";

    CountDownLatch firstReserved = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      // 事务一：占住键，不提交，等到放行信号才结束事务（提交）
      Future<Boolean> first =
          pool.submit(() ->
              transactions.execute(status -> {
                boolean reserved = gateway.tryReserve(userId, key, fingerprint);
                firstReserved.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException("等待放行时被中断", interrupted);
                }
                return reserved;
              }));
      assertThat(firstReserved.await(10, TimeUnit.SECONDS)).as("事务一应已占住键").isTrue();

      // 事务二：另一个线程、另一个事务，占同一个键——被事务一的未提交行挡住
      Future<SecondAttempt> second =
          pool.submit(() -> transactions.execute(status -> tryAndRead(userId, key)));

      // 放行之前事务二没有返回：超时是预期的
      assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS))
          .as("事务二应被事务一挡住")
          .isInstanceOf(TimeoutException.class);

      // 事务二发出的插入出现在 pg_stat_activity 里：它真的在等事务一的行（这是“锁真的在等”的运行时证据）
      awaitBlockedInsertSession();

      release.countDown();
      SecondAttempt attempt = second.get(10, TimeUnit.SECONDS);
      // 事务一提交后，ON CONFLICT DO NOTHING 撞上已提交的行，插进去 0 行：返回假；
      // 同一个事务里的 findStored 读得到事务一写的行（READ COMMITTED，新语句看得见新提交的数据）
      assertThat(attempt.reserved()).as("事务一提交后事务二应占不住同一个键").isFalse();
      assertThat(attempt.stored())
          .hasValueSatisfying(stored -> {
            assertThat(stored.fingerprint()).isEqualTo(fingerprint);
            assertThat(stored.status()).as("第一次的结果还没有写回").isNull();
            assertThat(stored.body()).isNull();
          });
      assertThat(first.get(10, TimeUnit.SECONDS)).as("事务一自己应占住键").isTrue();
    } finally {
      // 兜底放行，把两个线程都收干净，不要让它们挂着。这里只收、只记结果，不抛和正文无关的异常；
      // 收没干净的断言放在 try 之外，免得盖掉正文里的原始异常
      release.countDown();
      pool.shutdownNow();
      try {
        poolTerminated = pool.awaitTermination(30, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    }
    assertThat(poolTerminated).as("线程应收干净").isTrue();
  }

  @Test
  @DisplayName("事务一回滚后键没有被占住，事务二占同一个键返回真（TXN-D08）")
  void reservationSucceedsAfterFirstTransactionRollsBack() {
    // 设计 1.4 节第 3 步：业务失败时整个事务回滚，键的行也没了，客户端可以重试
    UUID userId = newUser();
    String key = "k1-" + randomSuffix();

    Boolean reservedByRolledBack =
        transactions.execute(status -> {
          boolean reserved = gateway.tryReserve(userId, key, "指纹一");
          status.setRollbackOnly();
          return reserved;
        });
    assertThat(reservedByRolledBack).as("回滚的事务里自己应占住键").isTrue();
    assertThat(queryKeyCount(userId)).as("回滚之后键的行不应存在").isZero();

    Boolean reservedBySecond =
        transactions.execute(status -> gateway.tryReserve(userId, key, "指纹一"));
    assertThat(reservedBySecond).as("键随回滚释放，同一个键可以重试").isTrue();
    assertThat(queryKeyCount(userId)).isEqualTo(1);
  }

  @Test
  @DisplayName("响应对象由适配器序列化后经 jsonb 存取：键按 jsonb 的规则重排、小数输出成字符串（实际行为）")
  void responseBodyRoundTripsThroughJsonb() {
    // response_body 是仓库里第一个 jsonb 列（设计 3.2 节）：适配器用自动装配的 ObjectMapper 把对象序列化成 JSON 再写
    // ?::jsonb（调整二：应用层不依赖 Jackson）。jsonb 按自己的规则重排对象的键（先按长度、再按字节序）、补上分隔的空格；
    // BigDecimal 按应用的约定输出成字符串（接口设计 2.2 节第 6 条），jsonb 里原样保留
    UUID userId = newUser();
    String key = "k1-" + randomSuffix();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("amount", new BigDecimal("12.50"));
    body.put("note", "午饭");
    body.put("id", key);

    transactions.execute(status -> {
      assertThat(gateway.tryReserve(userId, key, "指纹一")).isTrue();
      gateway.storeResponse(userId, key, 201, body);
      Optional<StoredResponse> stored = gateway.findStored(userId, key);
      assertThat(stored)
          .hasValueSatisfying(response -> {
            assertThat(response.status()).isEqualTo(201);
            // 键的重排：id（2 个字节）在前、note（4 个字节）居中、amount（6 个字节）在后；分隔符带空格；中文原样
            assertThat(response.body())
                .isEqualTo("{\"id\": \"" + key + "\", \"note\": \"午饭\", \"amount\": \"12.50\"}");
          });
      return null;
    });
    // 同一个事务里写的，提交之后别的连接读得到
    Optional<StoredResponse> committed =
        transactions.execute(status -> gateway.findStored(userId, key));
    assertThat(committed)
        .hasValueSatisfying(response -> assertThat(response.body()).contains("12.50"));
  }

  @Test
  @DisplayName("不在事务里调用 tryReserve：行立即提交，别的连接看得见（本版本的实际行为）")
  void tryReserveWithoutTransactionCommitsImmediately() {
    // 适配器不在方法里自己开事务：没有外层事务时 JdbcTemplate 的语句按自动提交执行、立即提交。
    // 应用服务漏了事务时不会静默地什么都不做，键的行会立刻对外可见
    UUID userId = newUser();
    String key = "k1-" + randomSuffix();

    assertThat(gateway.tryReserve(userId, key, "指纹一")).isTrue();
    assertThat(queryKeyCount(userId)).as("自动提交的行别的连接读得到").isEqualTo(1);
  }

  @Test
  @DisplayName("deleteOlderThan 删的是所有用户的过期键：自己的过期键没了、新鲜键还在，返回值不少于 1")
  void deleteOlderThanDeletesOnlyOlderRows() {
    // 清除任务按 created_at 删过期的键（接口设计第 6 章第 3 条：键保存 24 小时）；分批、边界和返回的行数由 Task 8 的 TXN-D09 钉。
    // 测试库是各个测试类共享的，别的用例会留下自己的键行（Task 6 的集成测试留下的是用户名前缀 txn 的用户的键），
    // 所以这里只断言自己造的两行，返回值只断言不少于 1
    UUID userId = newUser();
    String freshKey = "k1-" + randomSuffix();
    String staleKey = "k2-" + randomSuffix();
    insertKey(userId, freshKey, OffsetDateTime.now(ZoneOffset.UTC));
    insertKey(userId, staleKey, OffsetDateTime.now(ZoneOffset.UTC).minusHours(48));

    int deleted =
        gateway.deleteOlderThan(
            OffsetDateTime.now(ZoneOffset.UTC).minusHours(24).toInstant(), 1000);

    assertThat(deleted).isGreaterThanOrEqualTo(1);
    assertThat(queryKeyCount(userId)).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM idempotency_keys WHERE user_id = ?::uuid AND idempotency_key = ?",
                Integer.class,
                userId.toString(),
                freshKey))
        .isEqualTo(1);
  }

  @Test
  @DisplayName("查不到的键返回空；同一个用户的新键占得住")
  void findStoredReturnsEmptyForUnknownKey() {
    UUID userId = newUser();
    String key = "k1-" + randomSuffix();

    assertThat(gateway.findStored(userId, key)).isEmpty();
    Boolean reserved = transactions.execute(status -> gateway.tryReserve(userId, key, "指纹一"));
    assertThat(reserved).isTrue();
    Optional<StoredResponse> stored =
        transactions.execute(status -> gateway.findStored(userId, key));
    assertThat(stored)
        .hasValueSatisfying(response -> assertThat(response.fingerprint()).isEqualTo("指纹一"));
  }

  /** 在一个事务里占同一个键，并读同一个键的行：事务二要用的一步。 */
  private SecondAttempt tryAndRead(UUID userId, String key) {
    boolean reserved = gateway.tryReserve(userId, key, "指纹一");
    return new SecondAttempt(reserved, gateway.findStored(userId, key));
  }

  /** 事务二的结果：有没有占住键，和同一个事务里读到的行。 */
  private record SecondAttempt(boolean reserved, Optional<StoredResponse> stored) {}

  /**
   * 轮询等被挡住的会话出现：单次快照可能在事务二还没走到锁等待之前查到空（很慢的运行器上尤其如此）， 所以最多等 {@value BLOCKED_SESSION_TIMEOUT_SECONDS}
   * 秒、每 {@value BLOCKED_SESSION_POLL_MILLIS} 毫秒查一次 pg_stat_activity， 等到 wait_event_type = 'Lock'
   * 且语句落在 idempotency_keys 上的行为止； 等不到才判失败，失败信息里把当时查到的会话打出来，方便排查。
   */
  private void awaitBlockedInsertSession() throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BLOCKED_SESSION_TIMEOUT_SECONDS);
    List<String> lockedSessions = List.of();
    while (System.nanoTime() < deadline) {
      lockedSessions =
          jdbcTemplate.queryForList(
              "SELECT pid::text || ' ' || coalesce(wait_event, '') || ' | ' || query"
                  + " FROM pg_stat_activity WHERE wait_event_type = 'Lock'",
              String.class);
      if (lockedSessions.stream().anyMatch(session -> session.contains("idempotency_keys"))) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(BLOCKED_SESSION_POLL_MILLIS);
    }
    fail(
        BLOCKED_SESSION_TIMEOUT_SECONDS
            + " 秒内没有等到等键行的会话（wait_event_type = 'Lock'、语句落在 idempotency_keys 上）；当时查到的会话："
            + lockedSessions);
  }

  /** 直接插一行幂等键：结果两列为空，时间为传入的时刻（deleteOlderThan 的用例要能造出过期的行）。 */
  private void insertKey(UUID userId, String key, OffsetDateTime createdAt) {
    jdbcTemplate.update(
        """
        INSERT INTO idempotency_keys (id, user_id, idempotency_key, request_fingerprint,
            response_status, response_body, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, '指纹', NULL, NULL, ?, ?)
        """,
        UUID.randomUUID().toString(),
        userId.toString(),
        key,
        createdAt,
        createdAt);
  }

  /** 这个用户的键的行数。 */
  private int queryKeyCount(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM idempotency_keys WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  /** 直接造一个用户（没有账本和会话），返回标识。 */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "idem" + randomSuffix(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 每个用例自己造数据：键和用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
