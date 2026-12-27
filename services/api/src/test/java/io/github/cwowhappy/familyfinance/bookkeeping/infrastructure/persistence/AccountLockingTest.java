package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 账户的行锁（设计 1.5 节；决策 04）：加锁的查询真的挡得住另一个事务，直到持锁的事务结束。 用例是
 * TXN-D10（test-cases/记账.md），另加无事务调用、空集合、排序和账本隔离的几条口径。
 *
 * <p>锁在事务结束才放开，所以仓储实现不自己包事务；测试里用 {@code TransactionTemplate} 把调用包在事务里（照补充说明的写法）。 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class AccountLockingTest extends AbstractIntegrationTest {

  @Autowired private AccountRepository accountRepository;

  @Autowired private TransactionTemplate transactions;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 等被挡住的会话出现的上限：很慢的运行器上事务二从提交任务到走到锁等待可能要一会儿，放宽一些只会在真出问题时多等，不会放过问题。 */
  private static final long BLOCKED_SESSION_TIMEOUT_SECONDS = 10;

  /** 轮询 pg_stat_activity 的间隔。 */
  private static final long BLOCKED_SESSION_POLL_MILLIS = 50;

  @Test
  @DisplayName("事务一锁住账户未提交，事务二在另一个线程被挡住，事务一结束才返回（TXN-D10）")
  void lockingBlocksSecondTransactionUntilFirstFinishes() throws Exception {
    // TXN-D10（设计 1.5；决策 04）：事务一 findAllForUpdate 后不提交；事务二在另一个线程、另一个事务里调同一个方法，
    // 在事务一结束之前拿不到返回（Future.get 超时是预期），放行之后才返回
    UUID ledgerP = newLedger();
    UUID accountA = UUID.randomUUID();
    insertAccount(accountA, ledgerP);

    CountDownLatch lockHeld = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      // 事务一：锁住 A 的行，不提交，等到放行信号才结束事务
      Future<?> first =
          pool.submit(() ->
              transactions.execute(status -> {
                accountRepository.findAllForUpdate(ledgerP, List.of(accountA));
                lockHeld.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException("等待放行时被中断", interrupted);
                }
                return null;
              }));
      assertThat(lockHeld.await(10, TimeUnit.SECONDS)).as("事务一应已拿到锁").isTrue();

      // 事务二：另一个线程、另一个事务，锁同一行
      Future<List<Account>> second =
          pool.submit(() ->
              transactions.execute(
                  status -> accountRepository.findAllForUpdate(ledgerP, List.of(accountA))));

      // 放行之前事务二没有返回：超时是预期的
      assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS))
          .as("事务二应被事务一挡住")
          .isInstanceOf(TimeoutException.class);

      // 事务二发出的加锁语句出现在 pg_stat_activity 里：它真的在等行锁（评审意见：这是“锁真的在等、线程也起来了”的唯一运行时证据）
      awaitBlockedLockSession();

      release.countDown();
      List<Account> lockedFromSecond = second.get(10, TimeUnit.SECONDS);
      assertThat(lockedFromSecond).hasSize(1);
      assertThat(lockedFromSecond.get(0).getId()).isEqualTo(accountA);
      first.get(10, TimeUnit.SECONDS);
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

  /**
   * 轮询等被挡住的会话出现：单次快照可能在事务二还没走到锁等待之前查到空（很慢的运行器上尤其如此）， 所以最多等 {@value BLOCKED_SESSION_TIMEOUT_SECONDS}
   * 秒、每 {@value BLOCKED_SESSION_POLL_MILLIS} 毫秒查一次 pg_stat_activity， 等到 wait_event_type = 'Lock'
   * 且语句含 {@code for no key update}（这个版本 Hibernate 7.4 的 PESSIMISTIC_WRITE 在 PostgreSQL 上的实际语句）的行为止；
   * 等不到才判失败，失败信息里把当时查到的会话打出来，方便排查。
   */
  private void awaitBlockedLockSession() throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BLOCKED_SESSION_TIMEOUT_SECONDS);
    List<String> lockedSessions = List.of();
    while (System.nanoTime() < deadline) {
      lockedSessions =
          jdbcTemplate.queryForList(
              "SELECT pid::text || ' ' || coalesce(wait_event, '') || ' | ' || query"
                  + " FROM pg_stat_activity WHERE wait_event_type = 'Lock'",
              String.class);
      if (lockedSessions.stream().anyMatch(session -> session.contains("for no key update"))) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(BLOCKED_SESSION_POLL_MILLIS);
    }
    fail(
        BLOCKED_SESSION_TIMEOUT_SECONDS
            + " 秒内没有等到等行锁的会话（wait_event_type = 'Lock'、语句含 for no key update）；当时查到的会话："
            + lockedSessions);
  }

  @Test
  @DisplayName("不在事务里调用加锁的查询：抛 InvalidDataAccessApiUsageException（本版本的实际行为）")
  void lockingQueryWithoutTransactionIsRejected() {
    // @Lock(PESSIMISTIC_WRITE) 要在事务里才生效（补充说明）：仓储实现不自己开事务，漏了外层事务的话不会静默地不加锁。
    // 实际的行为：Hibernate 抛 TransactionRequiredException("No active transaction")，
    // Spring Data JPA 的仓储代理把它翻译成 InvalidDataAccessApiUsageException（消息不变）再交出来
    UUID ledgerP = newLedger();
    UUID accountA = UUID.randomUUID();
    insertAccount(accountA, ledgerP);

    assertThatThrownBy(() -> accountRepository.findByIdForUpdate(ledgerP, accountA))
        .isInstanceOf(InvalidDataAccessApiUsageException.class)
        .hasMessageContaining("No active transaction");
  }

  @Test
  @DisplayName("空集合直接返回空列表不发查询；返回的实例按标识从小到大排，跨账本的账户不进来")
  void findAllForUpdateGuardsEmptyCollectionAndOrdersById() {
    UUID ledgerP = newLedger();
    // 标识顺序和插入顺序相反：先插 …0002，再插 …0001，返回仍按标识从小到大（设计 1.5 节：按同一个顺序拿锁）
    UUID accountB = UUID.fromString("00000000-0000-0000-0000-000000000002");
    UUID accountA = UUID.fromString("00000000-0000-0000-0000-000000000001");
    insertAccount(accountB, ledgerP);
    insertAccount(accountA, ledgerP);
    UUID ledgerQ = newLedger();
    insertAccount(UUID.randomUUID(), ledgerQ);

    // 空集合不在事务里调用也不抛：根本没发查询（发了的话这个版本会抛 TransactionRequiredException）
    assertThat(accountRepository.findAllForUpdate(ledgerP, List.of())).isEmpty();

    List<Account> locked =
        transactions.execute(
            status -> accountRepository.findAllForUpdate(ledgerP, List.of(accountB, accountA)));
    assertThat(locked).extracting(Account::getId).containsExactly(accountA, accountB);

    // 单个账户：本账本里取得到，别的标识为空（账本的隔离）
    Optional<Account> byId =
        transactions.execute(status -> accountRepository.findByIdForUpdate(ledgerP, accountA));
    assertThat(byId).map(Account::getId).contains(accountA);
    Optional<Account> missing =
        transactions.execute(
            status -> accountRepository.findByIdForUpdate(ledgerP, UUID.randomUUID()));
    assertThat(missing).isEmpty();
  }

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = newUserWithoutLedger();
    UUID ledgerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '测试账本', 'default', 'CNY', 'ACTIVE',
            NULL, ?::uuid, ?::uuid, ?, ?)
        """,
        ledgerId.toString(),
        userId.toString(),
        userId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return ledgerId;
  }

  /** 直接造一个用户（没有账本和会话），返回标识。 */
  private UUID newUserWithoutLedger() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "lock" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行账户：现金类型，币种人民币，期初 0、期初日期 2026-12-01，排序 1，创建人为空；名称加随机后缀，同一个账本里不重名。 */
  private void insertAccount(UUID id, UUID ledgerId) {
    jdbcTemplate.update(
        """
        INSERT INTO accounts (id, ledger_id, name, type, currency_code, icon, opening_balance,
            opening_date, status, sort_order, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, 'CASH', 'CNY', 'icon', 0, DATE '2026-12-01',
            'ACTIVE', 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        "工资卡" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }
}
