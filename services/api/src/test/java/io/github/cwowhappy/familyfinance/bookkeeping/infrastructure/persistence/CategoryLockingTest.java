package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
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
 * 分类的行锁（设计 1.5 节；决策 04）：加锁的查询真的挡得住另一个事务，直到持锁的事务提交。 用例是
 * CAT-D08（test-cases/分类与标签.md），另加无事务调用、空集合和账本隔离的几条口径 （照 {@code AccountLockingTest} 的写法）。
 *
 * <p>锁在事务结束才放开，所以仓储实现不自己包事务；测试里用 {@code TransactionTemplate} 把调用包在事务里。 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class CategoryLockingTest extends AbstractIntegrationTest {

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TransactionTemplate transactions;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 等被挡住的会话出现的上限：很慢的运行器上事务二从提交任务到走到锁等待可能要一会儿，放宽一些只会在真出问题时多等，不会放过问题。 */
  private static final long BLOCKED_SESSION_TIMEOUT_SECONDS = 10;

  /** 轮询 pg_stat_activity 的间隔。 */
  private static final long BLOCKED_SESSION_POLL_MILLIS = 50;

  @Test
  @DisplayName("事务一锁住两个分类并改成已隐藏未提交，事务二在另一个线程被挡住，事务一提交后才拿到提交之后的值（CAT-D08）")
  void lockingBlocksSecondTransactionUntilFirstFinishes() throws Exception {
    // CAT-D08（设计 1.5 节；决策 04）：事务一 findAllForUpdate 后改 咖啡 的状态、保存，不提交；
    // 事务二在另一个线程、另一个事务里锁同样的两行，在事务一提交之前拿不到返回（Future.get 超时是预期），
    // 放行之后才拿到两行，状态是事务一提交之后的值；两边的次序都按标识从小到大
    UUID ledgerP = newLedger();
    // 标识顺序和插入顺序相反：先插 …0002，再插 …0001，返回仍按标识从小到大（设计 1.5 节：按同一个顺序拿锁）
    UUID diningId = UUID.fromString("00000000-0000-0000-0000-000000000001");
    UUID coffeeId = UUID.fromString("00000000-0000-0000-0000-000000000002");
    insertCategory(coffeeId, ledgerP, "EXPENSE", null, "咖啡", "ACTIVE");
    insertCategory(diningId, ledgerP, "EXPENSE", null, "餐饮", "ACTIVE");

    CountDownLatch lockHeld = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      // 事务一：锁住两行，把 咖啡 隐藏并保存，不提交，等到放行信号才结束事务
      Future<List<Category>> first =
          pool.submit(() ->
              transactions.execute(status -> {
                List<Category> locked =
                    categoryRepository.findAllForUpdate(ledgerP, List.of(coffeeId, diningId));
                Category coffee =
                    locked.stream()
                        .filter(c -> c.getId().equals(coffeeId))
                        .findFirst()
                        .orElseThrow();
                coffee.hide(Instant.now());
                categoryRepository.save(coffee);
                lockHeld.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException("等待放行时被中断", interrupted);
                }
                return locked;
              }));
      assertThat(lockHeld.await(10, TimeUnit.SECONDS)).as("事务一应已拿到锁").isTrue();

      // 事务二：另一个线程、另一个事务，锁同样的两行
      Future<List<Category>> second =
          pool.submit(() ->
              transactions.execute(status ->
                  categoryRepository.findAllForUpdate(ledgerP, List.of(coffeeId, diningId))));

      // 放行之前事务二没有返回：超时是预期的
      assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS))
          .as("事务二应被事务一挡住")
          .isInstanceOf(TimeoutException.class);

      // 事务二发出的加锁语句出现在 pg_stat_activity 里：它真的在等行锁（设计第 5 章第 3 条：样本，见报告）
      awaitBlockedLockSession();

      release.countDown();
      // 事务一提交之后事务二才拿到两行：咖啡 的状态是事务一提交之后的（已隐藏），次序按标识从小到大
      List<Category> lockedFromSecond = second.get(10, TimeUnit.SECONDS);
      assertThat(lockedFromSecond).extracting(Category::getId).containsExactly(diningId, coffeeId);
      assertThat(
              lockedFromSecond.stream()
                  .filter(c -> c.getId().equals(coffeeId))
                  .findFirst()
                  .orElseThrow()
                  .getStatus())
          .isEqualTo(CategoryStatus.HIDDEN);
      List<Category> lockedFromFirst = first.get(10, TimeUnit.SECONDS);
      assertThat(lockedFromFirst).extracting(Category::getId).containsExactly(diningId, coffeeId);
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
    insertCategory(UUID.randomUUID(), ledgerP, "EXPENSE", null, "咖啡", "ACTIVE");

    assertThatThrownBy(
            () -> categoryRepository.findAllForUpdate(ledgerP, List.of(UUID.randomUUID())))
        .isInstanceOf(InvalidDataAccessApiUsageException.class)
        .hasMessageContaining("No active transaction");
  }

  @Test
  @DisplayName("空集合直接返回空列表不发查询；跨账本的分类不进来")
  void findAllForUpdateGuardsEmptyCollectionAndFiltersByLedger() {
    UUID ledgerP = newLedger();
    UUID diningInP = UUID.randomUUID();
    insertCategory(diningInP, ledgerP, "EXPENSE", null, "餐饮", "ACTIVE");
    UUID ledgerQ = newLedger();
    UUID diningInQ = UUID.randomUUID();
    insertCategory(diningInQ, ledgerQ, "EXPENSE", null, "餐饮", "ACTIVE");

    // 空集合不在事务里调用也不抛：根本没发查询（发了的话这个版本会抛 TransactionRequiredException）
    assertThat(categoryRepository.findAllForUpdate(ledgerP, List.of())).isEmpty();

    // 在事务里锁别的账本的分类的标识：账本的隔离，结果为空
    List<Category> locked =
        transactions.execute(
            status -> categoryRepository.findAllForUpdate(ledgerP, List.of(diningInQ)));
    assertThat(locked).isEmpty();
  }

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "catlock" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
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

  /** 直接插一行分类：一级，排序 1，创建人为空，预置标记为真；类型、名称和状态照传入的值。 */
  private void insertCategory(
      UUID id, UUID ledgerId, String type, UUID parentId, String name, String status) {
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?::uuid, ?, NULL, false, false, true, ?, 1, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        type,
        parentId == null ? null : parentId.toString(),
        name,
        status,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }
}
