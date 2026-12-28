package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.family.domain.Family;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaFamilies extends JpaRepository<Family, UUID> {

  /** 按标识读家庭，成员关系和邀请一起取（聚合要整体读出；先例：{@code JpaLedgers} 的 {@code findById}）。 */
  @Override
  @EntityGraph(attributePaths = {"memberships", "invitations"})
  Optional<Family> findById(UUID id);

  /**
   * 锁住并取回家庭（设计 1.7 节；决策 01）：悲观写锁加在方法声明上（先例：{@code JpaAccounts} 的 {@code findByIdForUpdate}）， 不用原生
   * SQL。 这个版本（Spring Data JPA 4.1.4 带的 Hibernate ORM 7.4）里 {@code PESSIMISTIC_WRITE} 经 {@code
   * PostgreSQLDialect.getForUpdateString()} 发到 PostgreSQL 的是 {@code for no key update}：
   * 挡得住同一行的并发修改，又不连引用它的外键插入、唯一约束检查。要在事务里调用才生效，锁在事务结束才放开。
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select f from Family f where f.id = :id")
  Optional<Family> findByIdForUpdate(@Param("id") UUID id);
}
