package io.github.cwowhappy.familyfinance.family.application;

import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.ledger.application.ActiveFamilyMembership;
import io.github.cwowhappy.familyfinance.ledger.application.FamilyMembershipQuery;
import io.github.cwowhappy.familyfinance.ledger.application.FamilyRoleView;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link FamilyMembershipQuery} 的实现（设计 1.4 节）：直接查家庭仓储里状态正常的成员关系， 把角色对应成端口的视图。
 *
 * <p>只依赖 {@link FamilyRepository}，不经任何应用服务—— {@code ledger} 的权限判定依赖这个端口，端口再依赖应用服务就会结成 bean 的构造注入的环
 * （依赖链是 LedgerAccessService → 本类 → 仓储，没有环）。应用的注解加在应用层的类上（代码规范 3.5）。
 */
@Service
public class FamilyMembershipQueryImpl implements FamilyMembershipQuery {

  private final FamilyRepository families;

  public FamilyMembershipQueryImpl(FamilyRepository families) {
    this.families = families;
  }

  @Override
  @Transactional(readOnly = true)
  public Optional<ActiveFamilyMembership> activeMembershipOf(UUID userId) {
    return families
        .findActiveMembershipOf(userId)
        .map(view ->
            new ActiveFamilyMembership(
                view.familyId(), FamilyRoleView.valueOf(view.role().name())));
  }
}
