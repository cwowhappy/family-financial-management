package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TagRepository;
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
 * 标签仓储的实现。具体的技术（Spring Data JPA）只出现在这里。
 *
 * <p>主键由应用赋值（决策 13）：标识保存前就有值，而 Spring Data 的 save 只凭标识是否为空判断新实体（没有 {@code @Version} 时看标识），
 * 会把没保存过的聚合也拿去 merge——多一次查询、返回的还不是传入的那个实例， 所以 {@link #save(Tag)} 按聚合自己的“是否已保存”标记区分 persist 和 merge。
 * 事务的边界仍在应用层（代码规范 3.8）；这里用编程式的事务模板只是为了在没有外层事务时（集成测试、运维脚本）也能跑，有外层事务时加入它。
 */
@Repository
class TagRepositoryImpl implements TagRepository {

  private static final Logger log = LoggerFactory.getLogger(TagRepositoryImpl.class);

  private final JpaTags jpa;

  private final EntityManager entityManager;

  private final TransactionTemplate transactions;

  TagRepositoryImpl(JpaTags jpa, EntityManager entityManager, TransactionTemplate transactions) {
    this.jpa = jpa;
    this.entityManager = entityManager;
    this.transactions = transactions;
  }

  @Override
  public Tag save(Tag tag) {
    return transactions.execute(status -> {
      Tag managed = tag.isNew() ? persist(tag) : entityManager.merge(tag);
      // 立即把 INSERT/UPDATE 发出去：账本内不重名的唯一约束（ux_tags_ledger_id_name）的违例
      // 在 save 处抛出（注入的 EntityManager 是 Spring 的共享代理，违例在这里已被翻译），应用服务的
      // try/catch 才接得住、翻成 TAG_NAME_DUPLICATE（设计 1.6 节）；没有这一步，违例要等外层事务提交时才
      // 冒出来，应用服务拦不住，并发的重名会变成 500。
      entityManager.flush();
      return managed;
    });
  }

  @Override
  public List<Tag> findByLedgerId(UUID ledgerId) {
    log.debug("查询账本 {} 的标签", ledgerId);
    return sorted(new ArrayList<>(jpa.findByLedgerId(ledgerId)));
  }

  @Override
  public Optional<Tag> findByLedgerIdAndId(UUID ledgerId, UUID tagId) {
    return jpa.findByLedgerIdAndId(ledgerId, tagId);
  }

  @Override
  public Optional<Tag> findByLedgerIdAndName(UUID ledgerId, String name) {
    log.debug("按名称查询账本 {} 的标签", ledgerId);
    return jpa.findByLedgerIdAndName(ledgerId, name);
  }

  @Override
  public long countByLedgerId(UUID ledgerId) {
    log.debug("数账本 {} 的标签", ledgerId);
    return jpa.countByLedgerId(ledgerId);
  }

  @Override
  public void delete(Tag tag) {
    transactions.execute(status -> {
      // 传来的可能是刚保存的受管实例，也可能是别处读出的游离实例：先并进当前事务再删
      Tag managed = entityManager.contains(tag) ? tag : entityManager.merge(tag);
      entityManager.remove(managed);
      return null;
    });
  }

  @Override
  public int deleteAllByLedgerId(UUID ledgerId) {
    // 事务模板的说明同 save（@Modifying 的查询没有事务跑不了）；批量删除绕过持久化上下文（接口上的注释写全了）
    int deleted = transactions.execute(status -> jpa.deleteAllByLedgerId(ledgerId));
    log.debug("账本 {} 清数据删掉 {} 个标签", ledgerId, deleted);
    return deleted;
  }

  /** 按名称、标识：按名称排（设计 1.3 节 {@code GET /tags} 的顺序），名称相同时按标识兜底（结果稳定）。 */
  private static List<Tag> sorted(List<Tag> tags) {
    tags.sort(Comparator.comparing(Tag::getName).thenComparing(Tag::getId));
    return tags;
  }

  /** 插入并返回受管实例。 */
  private Tag persist(Tag tag) {
    entityManager.persist(tag);
    return tag;
  }
}
