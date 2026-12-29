package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.Collection;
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
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #save(Category)} 和 {@link #saveAll(List)}
 * 按聚合自己的“是否已保存”标记区分 persist 和 merge， 53 行预置分类在同一个事务里成批写入（BR-09）。 事务的边界仍在应用层（代码规范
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
  public Category save(Category category) {
    return transactions.execute(status -> {
      Category managed = category.isNew() ? persist(category) : entityManager.merge(category);
      // 立即把 INSERT/UPDATE 发出去：账本内不重名的唯一约束（ux_categories_ledger_id_type_parent_id_name）的违例
      // 在 save 处抛出（注入的 EntityManager 是 Spring 的共享代理，违例在这里已被翻译），应用服务的
      // try/catch 才接得住、翻成 CAT_NAME_DUPLICATE（设计 1.6 节）；没有这一步，违例要等外层事务提交时才
      // 冒出来，应用服务拦不住，并发的重名会变成 500。
      entityManager.flush();
      return managed;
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

  @Override
  public Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id) {
    return jpa.findByLedgerIdAndId(ledgerId, id);
  }

  @Override
  public Optional<Category> findByLedgerIdAndTemplateId(UUID ledgerId, UUID templateId) {
    return jpa.findByLedgerIdAndTemplateId(ledgerId, templateId);
  }

  @Override
  public Optional<Category> findTopLevelByLedgerIdAndTypeAndName(
      UUID ledgerId, CategoryType type, String name) {
    return jpa.findTopLevelByLedgerIdAndTypeAndName(ledgerId, type, name);
  }

  @Override
  public List<Category> findAllForUpdate(UUID ledgerId, Collection<UUID> ids) {
    if (ids.isEmpty()) {
      // in :ids 遇到空集合生成不出合法的 SQL：直接返回空，不发查询
      return List.of();
    }
    // 不在这里包事务：@Lock 要在事务里才生效，锁在事务结束才放开，自己开一个短事务查完锁就没了。
    // 事务的边界在应用服务的公开方法上（决策 04），有外层事务时这里照调即得
    List<Category> locked = jpa.findAllForUpdate(ledgerId, ids);
    log.debug("锁住账本 {} 的 {} 行分类", ledgerId, locked.size());
    return locked;
  }

  @Override
  public void delete(Category category) {
    transactions.execute(status -> {
      // 传来的可能是锁住的受管实例，也可能是别处读出的游离实例：先并进当前事务再删
      Category managed =
          entityManager.contains(category) ? category : entityManager.merge(category);
      entityManager.remove(managed);
      return null;
    });
  }

  @Override
  public int deleteAllByLedgerId(UUID ledgerId) {
    // 事务模板的说明同 save（@Modifying 的查询没有事务跑不了）；批量删除绕过持久化上下文（接口上的注释写全了）
    int deleted = transactions.execute(status -> jpa.deleteAllByLedgerId(ledgerId));
    log.debug("账本 {} 清数据删掉 {} 行分类（父子在同一条语句里删）", ledgerId, deleted);
    return deleted;
  }

  /** 按类型、排序、标识：类型的取值按枚举的声明顺序（收入在前），同一类型里按 sortOrder， 排序相同时按标识兜底（设计 1.2 节：排序值相同的时候结果稳定）。 */
  private static List<Category> sorted(List<Category> categories) {
    categories.sort(
        Comparator.comparing(Category::getType)
            .thenComparingInt(Category::getSortOrder)
            .thenComparing(Category::getId));
    return categories;
  }

  /** 插入并返回受管实例。 */
  private Category persist(Category category) {
    entityManager.persist(category);
    return category;
  }
}
