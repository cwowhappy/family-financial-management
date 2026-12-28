package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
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
 * 家庭的行锁（设计 1.7 节；决策 01）：{@code findForUpdate} 加的悲观锁真的挡得住另一个事务， 直到持锁的事务结束。用例是 FAM-D15，见
 * test-cases/家庭.md。
 *
 * <p>锁在事务结束才放开，所以仓储实现不自己包事务；测试里用 {@code TransactionTemplate} 把调用包在事务里 （照 {@code AccountLockingTest}
 * 的做法）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class FamilyLockingTest extends AbstractIntegrationTest {

  @Autowired private FamilyRepository familyRepository;

  @Autowired private TransactionTemplate transactions;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 等被挡住的会话出现的上限：很慢的运行器上事务二从提交任务到走到锁等待可能要一会儿，放宽一些只会在真出问题时多等，不会放过问题。 */
  private static final long BLOCKED_SESSION_TIMEOUT_SECONDS = 10;

  /** 轮询 pg_stat_activity 的间隔。 */
  private static final long BLOCKED_SESSION_POLL_MILLIS = 50;

  @Test
  @DisplayName("事务一锁住家庭未提交，事务二在另一个线程被挡住，事务一结束才返回（FAM-D15）")
  void lockingBlocksSecondTransactionUntilFirstFinishes() throws Exception {
    // FAM-D15（设计 1.7 节；决策 01）：事务一 findForUpdate 后不提交；事务二在另一个线程、另一个事务里调同一个方法，
    // 在事务一结束之前拿不到返回（Future.get 超时是预期），放行之后才返回
    UUID familyId = newFamily();

    CountDownLatch lockHeld = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      // 事务一：锁住家庭的行，不提交，等到放行信号才结束事务
      Future<?> first =
          pool.submit(() ->
              transactions.execute(status -> {
                familyRepository.findForUpdate(familyId);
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
      Future<Optional<Family>> second =
          pool.submit(
              () -> transactions.execute(status -> familyRepository.findForUpdate(familyId)));

      // 放行之前事务二没有返回：超时是预期的
      assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS))
          .as("事务二应被事务一挡住")
          .isInstanceOf(TimeoutException.class);

      // 事务二发出的加锁语句出现在 pg_stat_activity 里：它真的在等行锁（照 AccountLockingTest：
      // 这是“锁真的在等、线程也起来了”的唯一运行时证据；PESSIMISTIC_WRITE 在 PostgreSQL 上是 for no key update）
      awaitBlockedLockSession();

      release.countDown();
      Optional<Family> lockedFromSecond = second.get(10, TimeUnit.SECONDS);
      assertThat(lockedFromSecond).map(Family::getId).contains(familyId);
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

  @Test
  @DisplayName("不在事务里调用 findForUpdate：抛 InvalidDataAccessApiUsageException（本版本的实际行为）")
  void lockingQueryWithoutTransactionIsRejected() {
    // @Lock(PESSIMISTIC_WRITE) 要在事务里才生效（照 AccountLockingTest 的口径）：仓储实现不自己开事务，
    // 漏了外层事务的话不会静默地不加锁。实际的行为：Hibernate 抛 TransactionRequiredException，
    // Spring Data JPA 的仓储代理把它翻译成 InvalidDataAccessApiUsageException（消息不变）再交出来
    UUID familyId = newFamily();

    assertThatThrownBy(() -> familyRepository.findForUpdate(familyId))
        .isInstanceOf(InvalidDataAccessApiUsageException.class)
        .hasMessageContaining("No active transaction");
  }

  /**
   * 轮询等被挡住的会话出现：单次快照可能在事务二还没走到锁等待之前查到空（很慢的运行器上尤其如此）， 所以最多等 {@value BLOCKED_SESSION_TIMEOUT_SECONDS}
   * 秒、每 {@value BLOCKED_SESSION_POLL_MILLIS} 毫秒查一次 pg_stat_activity， 等到 wait_event_type = 'Lock'
   * 且语句含 {@code for no key update} 的行为止； 等不到才判失败，失败信息里把当时查到的会话打出来，方便排查。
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

  /** 直接造一个用户和家庭（创建人是这个用户），返回家庭的标识。 */
  private UUID newFamily() {
    UUID familyId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        createdBy.toString(),
        "faml" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    jdbcTemplate.update(
        """
        INSERT INTO families (id, name, avatar, status, created_by, created_at, updated_at)
        VALUES (?::uuid, '测试家庭', 'default', 'ACTIVE', ?::uuid, ?, ?)
        """,
        familyId.toString(),
        createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return familyId;
  }
}
