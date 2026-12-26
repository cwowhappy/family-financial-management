package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.User;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaUsers extends JpaRepository<User, UUID> {

  Optional<User> findByUsername(String username);
}
