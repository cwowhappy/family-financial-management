package io.github.cwowhappy.familyfinance.family.application;

import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.ProfileStatus;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 给 bookkeeping 用的成员档案的只读查询（设计 1.5 节）：{@code TransactionService} 落成员档案的规则时经它问 {@code family}（决策 07：
 * 必填与否按账本的类型在应用层判、引用的归属也在应用层核）， 模块之间只公开应用层（代码规范 3.4）。做成应用层的 {@code @Service} 类（Task 4 对 {@code
 * LedgerDataPurgeService} 的同一个裁决）； bean 的构造注入不成环——本类只依赖仓储和 {@link LedgerService}，不依赖任何记账的应用服务。
 *
 * <p>只读（事务的边界在公开方法上，代码规范 3.8）。按账本的标识找家庭用 {@link LedgerService#getLedger}（调用方已经判过权限，账本一定在）， 成员关系用
 * {@link FamilyRepository#findActiveMembershipOf}， 档案用 {@link MemberProfileRepository}。
 */
@Service
public class MemberProfileAccess {

  private final LedgerService ledgers;

  private final FamilyRepository families;

  private final MemberProfileRepository memberProfiles;

  public MemberProfileAccess(
      LedgerService ledgers, FamilyRepository families, MemberProfileRepository memberProfiles) {
    this.ledgers = ledgers;
    this.families = families;
    this.memberProfiles = memberProfiles;
  }

  /** 这个用户在这个账本所属的家庭里绑定的档案；个人账本、不是成员或者没有绑定时为空。 */
  @Transactional(readOnly = true)
  public Optional<UUID> boundProfileId(UUID ledgerId, UUID userId) {
    UUID familyId = familyIdOf(ledgerId);
    if (familyId == null) {
      // 个人账本（和示例账本）没有家庭，直接返回空
      return Optional.empty();
    }
    // 这个用户的状态正常的成员关系（BR-01：一个用户同时最多一条）不在这个家庭里时和不是成员一样，返回空
    boolean memberOfThisFamily =
        families
            .findActiveMembershipOf(userId)
            .map(view -> view.familyId().equals(familyId))
            .orElse(false);
    if (!memberOfThisFamily) {
      return Optional.empty();
    }
    Family family = families.findById(familyId).orElseThrow(() -> missingFamily(familyId));
    UUID membershipId = family.requireActiveMembership(userId).getId();
    return memberProfiles.findByMembershipId(membershipId).map(MemberProfile::getId);
  }

  /** 档案能不能被这个账本的流水引用：属于账本所属的家庭，状态正常（allowArchived 为真时已归档的也算）。 */
  @Transactional(readOnly = true)
  public boolean isUsable(UUID ledgerId, UUID profileId, boolean allowArchived) {
    UUID familyId = familyIdOf(ledgerId);
    if (familyId == null) {
      return false;
    }
    return memberProfiles
        .findByFamilyIdAndId(familyId, profileId)
        .filter(profile ->
            profile.getStatus() == ProfileStatus.ACTIVE
                || (allowArchived && profile.getStatus() == ProfileStatus.ARCHIVED))
        .isPresent();
  }

  /** 一批档案的姓名；空集合不发查询。 */
  @Transactional(readOnly = true)
  public Map<UUID, String> namesOf(Collection<UUID> profileIds) {
    if (profileIds.isEmpty()) {
      // in :ids 遇到空集合生成不出合法的 SQL：直接返回空，不发查询
      return Map.of();
    }
    return memberProfiles.findByIds(profileIds).stream()
        .collect(
            Collectors.toMap(
                MemberProfile::getId, MemberProfile::getName, (a, b) -> a, LinkedHashMap::new));
  }

  /** 账本归属的家庭：个人账本（和示例账本）没有，返回 {@code null}。 */
  private UUID familyIdOf(UUID ledgerId) {
    return ledgers.getLedger(ledgerId).familyId();
  }

  /** 成员关系指向的家庭不在：预料之外的错误（外键保证它存在），和 {@code MemberProfileService} 的口径一致。 */
  private static IllegalStateException missingFamily(UUID familyId) {
    return new IllegalStateException("成员关系指向的家庭不存在：" + familyId);
  }
}
