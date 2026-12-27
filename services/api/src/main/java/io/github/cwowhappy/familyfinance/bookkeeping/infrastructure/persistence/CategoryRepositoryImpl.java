package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 分类仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：标识保存前就有值，而 Spring Data 的 save 只凭标识是否为空判断新实体（没有 {@code @Version} 时看标识），
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #saveAll(List)} 按聚合自己的“是否已保存”标记区分 persist 和
 * merge， 53 行预置分类在同一个事务里成批写入（BR-09）。 事务的边界仍在应用层（代码规范
 * 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class CategoryRepositoryImpl implements CategoryRepository {

  private static final Logger log = LoggerFactory.getLogger(CategoryRepositoryImpl.class);

  private final JpaCategories jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  CategoryRepositoryImpl(
      JpaCategories jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public List<Category> saveAll(List<Category> categories) {
    return transactions.execute(status -> {
      List<Category> managed = new ArrayList<>(categories.size());
      for (Category category : categories) {
        if (category.isNew()) {
          entityManager.persist(category);
          managed.add(category);
        } else {
          managed.add(entityManager.merge(category));
        }
      }
      return List.copyOf(managed);
    });
  }

  @Override
  public List<Category> findAllByLedgerId(UUID ledgerId) {
    log.debug("查询账本 {} 的分类", ledgerId);
    return sorted(new ArrayList<>(jpa.findByLedgerId(ledgerId)));
  }

  @Override
  public List<Category> findAllByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status) {
    log.debug("查询账本 {} 状态为 {} 的分类", ledgerId, status);
    return sorted(new ArrayList<>(jpa.findByLedgerIdAndStatus(ledgerId, status)));
  }

  /** 按类型、排序：类型的取值按枚举的声明顺序（收入在前），同一类型里按 sortOrder（照 {@code findAllByLedgerId} 现在的做法）。 */
  private static List<Category> sorted(List<Category> categories) {
    categories.sort(
        Comparator.comparing(Category::getType).thenComparingInt(Category::getSortOrder));
    return categories;
  }

  @Override
  public Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id) {
    return jpa.findByLedgerIdAndId(ledgerId, id);
  }
}
