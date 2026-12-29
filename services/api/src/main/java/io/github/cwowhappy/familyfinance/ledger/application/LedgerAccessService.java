package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRole;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.LedgerAccessDeniedException;
import io.github.cwowhappy.familyfinance.ledger.domain.service.PermissionMatrixDomainService;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 账本访问权限的判定（GR-02、GR-03；安全设计 4.1，决策 12）：每个涉及账本的请求都经过这里的统一校验， 是判定的唯一入口（设计 1.3 节）。
 *
 * <p>账本不存在、这个用户没有角色、角色不够，三种情况抛同一个 {@link LedgerAccessDeniedException}（接口设计 4.3 节）——
 * 不区分原因，也不泄露账本是否存在。
 *
 * <p>角色的来源分两种（设计 1.4 节）：个人账本和示例账本看归属用户；家庭账本经端口 {@link FamilyMembershipQuery} 问家庭模块 （F-001 的决策 12
 * 留的口子，由 {@code family.application.FamilyMembershipQueryImpl} 实现， {@code ledger} 不依赖 {@code
 * family}）。
 */
@Service
public class LedgerAccessService {

  private final LedgerRepository ledgers;

  private final PermissionMatrixDomainService permissionMatrix;

  private final FamilyMembershipQuery familyMemberships;

  public LedgerAccessService(
      LedgerRepository ledgers,
      PermissionMatrixDomainService permissionMatrix,
      FamilyMembershipQuery familyMemberships) {
    this.ledgers = ledgers;
    this.permissionMatrix = permissionMatrix;
    this.familyMemberships = familyMemberships;
  }

  /**
   * 查询对这个账本有没有给定的权限（GR-05）：不抛异常的判定。 账本不存在、这个用户没有角色、角色不够，答案都是“没有”。
   *
   * <p>这是访问判定的唯一入口（设计 1.3 节）：{@link #requireAccess} 用它抛异常， 别的用例用它把“访问不了”当作预期中的分支—— 不让异常穿过事务边界
   * （在同一个事务里捕获另一个事务方法抛出的异常，会把事务标记成 rollback-only，方法结束时以 {@code UnexpectedRollbackException} 收场）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   * @param permission 这次操作需要的权限
   * @return 允许做这个操作时为真
   */
  @Transactional(readOnly = true)
  public boolean canAccess(UUID userId, UUID ledgerId, LedgerPermission permission) {
    return allows(ledgers.findById(ledgerId).orElse(null), userId, permission);
  }

  /**
   * 判定权限并返回通过判定的账本：一次查询同时完成“有没有权限”和“把账本取出来”， 给同一个请求里两步并成一步的调用方用（账本详情）。
   *
   * <p>判定和 {@link #requireAccess} 完全一样：账本不存在、这个用户没有角色、角色不够， 抛的都是 {@link
   * LedgerAccessDeniedException}（接口设计 4.3 节），不泄露账本是否存在。 返回的是领域对象 {@code Ledger}，所以只给 ledger
   * 模块内部用——别的模块只能调用这个模块的应用层， 而它们引用不了 ledger 的领域类型（代码规范 3.4，由架构规则强制）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   * @param permission 这次操作需要的权限
   * @return 通过判定的账本
   */
  @Transactional(readOnly = true)
  public Ledger accessibleLedger(UUID userId, UUID ledgerId, LedgerPermission permission) {
    Ledger ledger = ledgers.findById(ledgerId).orElse(null);
    if (!allows(ledger, userId, permission)) {
      throw new LedgerAccessDeniedException();
    }
    return ledger;
  }

  /**
   * 要求对这个账本有给定的权限（GR-05）：查询不通过就抛 {@link LedgerAccessDeniedException}， 403，响应里不带任何数据。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   * @param permission 这次操作需要的权限
   */
  @Transactional(readOnly = true)
  public void requireAccess(UUID userId, UUID ledgerId, LedgerPermission permission) {
    if (!canAccess(userId, ledgerId, permission)) {
      throw new LedgerAccessDeniedException();
    }
  }

  /**
   * 要求对账本有读取权限（READ）：接口层用的便捷入口。权限的取值是领域层的枚举，接口层不引用领域类型 （代码规范 3.6，由架构规则强制），所以读取这一档在应用层固定下来。
   *
   * <p>判定和 {@link #requireAccess} 完全一样。这里是事务的入口，事务注解写在它上面；自己调用 requireAccess 不经过代理，那上面的注解在这条路径上不生效，
   * 语义并不受影响（两者都是只读）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   */
  @Transactional(readOnly = true)
  public void requireRead(UUID userId, UUID ledgerId) {
    requireAccess(userId, ledgerId, LedgerPermission.READ);
  }

  /**
   * 要求对账本有管理资金账户的权限（MANAGE_ACCOUNT）：别的模块的应用服务不引用这个模块的领域类型 （代码规范 3.4，由架构规则强制），所以写账户的这一档在应用层固定下来（照
   * {@link #requireRead} 的写法）。
   *
   * <p>判定和 {@link #requireAccess} 完全一样，账本不存在、不是自己的或角色不够都是同一个异常（GR-05）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   */
  @Transactional(readOnly = true)
  public void requireManageAccount(UUID userId, UUID ledgerId) {
    requireAccess(userId, ledgerId, LedgerPermission.MANAGE_ACCOUNT);
  }

  /**
   * 要求对账本有修改设置的权限（MANAGE_LEDGER_SETTINGS）：照 {@link #requireManageAccount}
   * 的写法在应用层固定一档（权限的取值在领域层，别的模块不引用）。 403 的口径照旧：成员、别的用户、别的家庭一律 403 且不带数据（设计 2.7 节）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   */
  @Transactional(readOnly = true)
  public void requireManageLedgerSettings(UUID userId, UUID ledgerId) {
    requireAccess(userId, ledgerId, LedgerPermission.MANAGE_LEDGER_SETTINGS);
  }

  /**
   * 要求对账本有记账的权限（RECORD_TRANSACTION）：照 {@link #requireManageAccount} 的写法在应用层固定一档（权限的取值在领域层，别的模块不引用）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   */
  @Transactional(readOnly = true)
  public void requireRecordTransaction(UUID userId, UUID ledgerId) {
    requireAccess(userId, ledgerId, LedgerPermission.RECORD_TRANSACTION);
  }

  /**
   * 要求对账本有管理分类和标签的权限（MANAGE_CATEGORY）：照 {@link #requireManageAccount}
   * 的写法在应用层固定一档（权限的取值在领域层，别的模块不引用）。
   *
   * <p>判定和 {@link #requireAccess} 完全一样，账本不存在、不是自己的或角色不够都是同一个异常（GR-05）。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   */
  @Transactional(readOnly = true)
  public void requireManageCategory(UUID userId, UUID ledgerId) {
    requireAccess(userId, ledgerId, LedgerPermission.MANAGE_CATEGORY);
  }

  /**
   * 要求对账本有修改和删除流水的权限（MODIFY_TRANSACTION）：同上，在应用层固定一档。
   *
   * @param userId 当前的用户
   * @param ledgerId 要访问的账本
   */
  @Transactional(readOnly = true)
  public void requireModifyTransaction(UUID userId, UUID ledgerId) {
    requireAccess(userId, ledgerId, LedgerPermission.MODIFY_TRANSACTION);
  }

  /** 判定这个用户对这个账本有没有给定的权限：账本不存在、状态不是正常、没有角色或角色不够都是“没有”。 判定只在这一个私有方法里做；角色从哪来由 {@link #roleIn} 决定。 */
  private boolean allows(Ledger ledger, UUID userId, LedgerPermission permission) {
    if (ledger == null) {
      return false;
    }
    // 状态不是正常的一律没有权限（设计 1.4 节）：解散家庭之后账本是已删除的，
    // 这时成员关系也已经结束，这一条是第二道保险
    if (ledger.getStatus() != LedgerStatus.ACTIVE) {
      return false;
    }
    return permissionMatrix.allows(
        ledger.getType(), roleIn(ledger, userId).orElse(null), permission);
  }

  /**
   * 这个用户在这个账本里的角色（GR-05）。个人账本和示例账本照旧：归属用户是本人的时候角色是 OWNER， 其余没有角色。家庭账本经端口问家庭模块（F-001 的决策 12 留的口子）：
   * 状态正常的成员关系在这个家庭里时， {@code ADMIN}、{@code MEMBER}、{@code READ_ONLY} 对应到 {@link LedgerRole} 的同名取值
   * （决策 02：OWNER 不用于家庭账本）；不在这个家庭、或者没有家庭，就没有角色。
   *
   * <p>包内可见：单元测试直接调它核对角色的解析（PER-U07）。
   *
   * <p>两个枚举靠取值的名字对应（{@code LedgerRole.valueOf}），{@link FamilyRoleView} 新增取值时 {@link LedgerRole}
   * 要同步， 否则这里会抛异常；{@code LedgerAccessServiceTest} 有一条用例守着两边一致。
   */
  Optional<LedgerRole> roleIn(Ledger ledger, UUID userId) {
    if (ledger.getType() == LedgerType.FAMILY) {
      return familyMemberships
          .activeMembershipOf(userId)
          .filter(membership -> membership.familyId().equals(ledger.getFamilyId().orElse(null)))
          .map(membership -> LedgerRole.valueOf(membership.role().name()));
    }
    return ledger.getOwnerUserId().filter(userId::equals).map(owner -> LedgerRole.OWNER);
  }
}
