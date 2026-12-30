package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodeRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 验证码仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：和 {@code SessionRepositoryImpl} 一样，按聚合是否保存过来区分 persist 和 merge。
 * 消费、失败计数和清理各是一条更新语句 （设计 1.2.3、1.6 节），不加载聚合。事务的边界仍在应用层（代码规范 3.8）； 这里用编程式的事务模板只是为了在没有外层事务时（集成测试）也能跑，
 * 有外层事务时加入它——校验的失败计数因此在落库事务之外独立提交，“错 5 次作废”不随异常回滚（设计 1.6 节）。
 */
@Repository
class VerificationCodeRepositoryImpl implements VerificationCodeRepository {

  private final JpaVerificationCodes jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  VerificationCodeRepositoryImpl(
      JpaVerificationCodes jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public VerificationCode save(VerificationCode code) {
    return transactions.execute(status -> {
      if (code.isNew()) {
        entityManager.persist(code);
        return code;
      }
      return entityManager.merge(code);
    });
  }

  @Override
  public Optional<VerificationCode> findLatestUsable(
      String phoneBlindIndex, VerificationCodePurpose purpose, Instant now) {
    Objects.requireNonNull(phoneBlindIndex, "手机号的盲索引不能为空");
    Objects.requireNonNull(purpose, "用途不能为空");
    List<VerificationCode> usable =
        jpa.findUsableByPhoneBlindIndexAndPurpose(phoneBlindIndex, purpose, now);
    // 按 createdAt 倒序的第一条就是最近一条（设计 1.2.3 节）
    return usable.isEmpty() ? Optional.empty() : Optional.of(usable.get(0));
  }

  @Override
  public Optional<VerificationCode> findLatest(
      String phoneBlindIndex, VerificationCodePurpose purpose) {
    Objects.requireNonNull(phoneBlindIndex, "手机号的盲索引不能为空");
    Objects.requireNonNull(purpose, "用途不能为空");
    // 只读查询不加事务模板（照 findLatestUsable）；按 createdAt 倒序的第一条就是最近一条，不管是否可用
    List<VerificationCode> rows =
        jpa.findByPhoneBlindIndexAndPurposeOrderByCreatedAtDesc(phoneBlindIndex, purpose);
    return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
  }

  @Override
  public int consumeIfUsable(UUID id, Instant now) {
    return transactions.execute(status -> jpa.consumeIfUsable(id, now));
  }

  @Override
  public int recordFailedAttempt(UUID id, Instant now) {
    return transactions.execute(
        status -> jpa.recordFailedAttempt(id, now, VerificationCode.MAX_ATTEMPTS));
  }

  @Override
  public int countSentByPhoneSince(String phoneBlindIndex, Instant since) {
    return jpa.countSentByPhoneSince(phoneBlindIndex, since);
  }

  @Override
  public int countSentByUserSince(UUID userId, Instant since) {
    return jpa.countSentByUserSince(userId, since);
  }

  @Override
  public void deleteById(UUID id) {
    transactions.executeWithoutResult(status -> jpa.deleteById(id));
  }

  @Override
  public int deleteExpiredBefore(Instant threshold) {
    return transactions.execute(status -> jpa.deleteExpiredBefore(threshold));
  }
}
