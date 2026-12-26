package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaAuditLogs extends JpaRepository<AuditLog, UUID> {

  @Modifying
  @Query("delete from AuditLog a where a.createdAt < :threshold")
  int deleteCreatedBefore(@Param("threshold") Instant threshold);
}
