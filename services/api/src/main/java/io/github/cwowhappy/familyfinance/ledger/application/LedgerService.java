package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategorySetupService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 账本的应用服务：创建个人账本和家庭账本、按标识读、判过权限取账本、列出一个人能访问的账本、把账本置为已删除。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）。读取的方法里只有 {@link #getLedgerFor} 判权限—— 权限的判定在 {@link
 * LedgerAccessService}（GR-02、GR-03）， 它把判过的账本带回来，同一个请求里不再查第二次； 其余读的方法不判权限，由调用方负责先校验再读。
 */
@Service
public class LedgerService {

  private final LedgerRepository ledgers;

  private final CategorySetupService categorySetup;

  private final UuidV7Generator idGenerator;

  private final LedgerAccessService access;

  private final FamilyMembershipQuery familyMemberships;

  public LedgerService(
      LedgerRepository ledgers,
      CategorySetupService categorySetup,
      UuidV7Generator idGenerator,
      LedgerAccessService access,
      FamilyMembershipQuery familyMemberships) {
    this.ledgers = ledgers;
    this.categorySetup = categorySetup;
    this.idGenerator = idGenerator;
    this.access = access;
    this.familyMemberships = familyMemberships;
  }

  /**
   * 注册成功时建个人账本（FS-ACC-02 第 1 步，ACC-R03）：名称、图标、币种这些默认值由聚合负责， 创建人是本人；预置分类的复制在同一个事务里（BR-09，设计 1.4
   * 节），要么都成功要么都不发生。
   *
   * @param ownerUserId 归属的用户，注册的用户自己
   * @param now 创建的时刻
   * @return 建好的账本
   */
  @Transactional
  public LedgerResponse createPersonalLedger(UUID ownerUserId, Instant now) {
    Ledger ledger =
        Ledger.createPersonal(
            idGenerator.next(), idGenerator.next(), ownerUserId, ownerUserId, now);
    Ledger saved = ledgers.save(ledger);
    categorySetup.copyPresetCategories(saved.getId(), now);
    return LedgerResponse.of(saved);
  }

  /**
   * 建家庭账本（设计 1.4 节）：名称取家庭的名称，图标、币种这些默认值由聚合负责； 预置分类的复制在同一个事务里（BR-09，和创建个人账本同一个做法）， 要么都成功要么都不发生。
   * 有没有资格建由调用方核对——家庭的应用服务在创建家庭的编排里调它。
   *
   * @param familyId 归属的家庭
   * @param name 名称，取家庭的名称
   * @param createdBy 创建人，建家庭的人
   * @param now 创建的时刻
   * @return 建好的账本
   */
  @Transactional
  public LedgerResponse createFamilyLedger(
      UUID familyId, String name, UUID createdBy, Instant now) {
    Ledger ledger =
        Ledger.createFamily(idGenerator.next(), idGenerator.next(), familyId, name, createdBy, now);
    Ledger saved = ledgers.save(ledger);
    categorySetup.copyPresetCategories(saved.getId(), now);
    return LedgerResponse.of(saved);
  }

  /**
   * 按标识读账本（设计 2.2 节的账本详情）。不判权限：调用方先过 {@link LedgerAccessService#requireAccess}，走到这里说明访问已通过，账本一定存在。
   *
   * <p>判权限和取账本要一次完成时用 {@link #getLedgerFor}；这个方法留给调用方已经判过权限的路径 （比如 AccountService 取账本启用的币种）。
   *
   * @param ledgerId 账本的标识
   * @return 账本
   */
  @Transactional(readOnly = true)
  public LedgerResponse getLedger(UUID ledgerId) {
    return ledgers
        .findById(ledgerId)
        .map(LedgerResponse::of)
        .orElseThrow(() -> new IllegalStateException("账本不存在：" + ledgerId));
  }

  /**
   * 判过读取权限之后取账本（设计 2.2 节的账本详情；GR-02、GR-03）：权限判定和取账本在同一次查询里完成， 账本不存在、访问不了或角色不够都是同一个 {@code
   * LedgerAccessDeniedException}（403，接口设计 4.3 节）。
   *
   * @param userId 当前的用户
   * @param ledgerId 账本的标识
   * @return 账本
   */
  @Transactional(readOnly = true)
  public LedgerResponse getLedgerFor(UUID userId, UUID ledgerId) {
    return LedgerResponse.of(access.accessibleLedger(userId, ledgerId, LedgerPermission.READ));
  }

  /**
   * 这个家庭状态正常的家庭账本（设计 1.4 节）：创建之后回给前端、解散时找出来用。 一个家庭最多一本正常的家庭账本（BR-02）。
   *
   * @param familyId 家庭的标识
   * @return 家庭账本，没有时为空（家庭已解散或者还没建过）
   */
  @Transactional(readOnly = true)
  public Optional<LedgerResponse> findFamilyLedger(UUID familyId) {
    return ledgers.findByFamilyId(familyId).stream().findFirst().map(LedgerResponse::of);
  }

  /**
   * 这个人能访问的账本（设计 1.4 节、2.4 节的账本列表）：自己的账本， 加上他有状态正常的成员关系的那个家庭的家庭账本（成员关系经端口问家庭模块）。 顺序稳定（接口设计 3.6 第 6
   * 条）：创建时间早的在前，同时创建的按标识。
   *
   * @param userId 当前的用户
   * @return 账本的列表
   */
  @Transactional(readOnly = true)
  public List<LedgerResponse> listAccessibleLedgers(UUID userId) {
    List<LedgerResponse> accessible =
        new ArrayList<>(
            ledgers.findByOwnerUserId(userId).stream().map(LedgerResponse::of).toList());
    // 自己调 findFamilyLedger 不经过代理，它的事务注解在这条路径上不生效；
    // 外层事务本来就是只读的，语义不受影响（照 LedgerAccessService.requireRead 的说明）
    familyMemberships
        .activeMembershipOf(userId)
        .flatMap(membership -> findFamilyLedger(membership.familyId()))
        .ifPresent(accessible::add);
    return accessible.stream()
        .sorted(Comparator.comparing(LedgerResponse::createdAt).thenComparing(LedgerResponse::id))
        .toList();
  }

  /**
   * 账本变为已删除（设计 1.4 节）：解散家庭时由家庭的应用服务调。 取不到账本按预料之外的错误处理（和 {@link #getLedger} 的口径一致）—— 调用方刚从 {@link
   * #findFamilyLedger} 里拿到标识，取不到说明数据出了问题。
   *
   * @param ledgerId 账本的标识
   * @param now 删除的时刻
   */
  @Transactional
  public void markDeleted(UUID ledgerId, Instant now) {
    Ledger ledger =
        ledgers
            .findById(ledgerId)
            .orElseThrow(() -> new IllegalStateException("账本不存在：" + ledgerId));
    ledger.delete(now);
    ledgers.save(ledger);
  }

  /**
   * 家庭改名时同步改家庭账本的名称（需求第 7 条；决策 16；设计 1.3 节）： {@code FamilyService.update} 在家庭保存之后调它——排它锁在家庭行之后（账本行
   * {@code findForUpdate}，设计 1.6 节的次序：家庭行在前、账本行在后）， {@code @Transactional} 加入调用方的事务。名称的规则在聚合的
   * {@code Ledger#rename}（家庭名已过聚合的核对，这里不会再拦）。 个人账本没有改名的入口：设置请求没有名称字段，本方法只按家庭找账本。
   *
   * <p>查不到家庭账本抛 {@link IllegalStateException}：每个家庭都有账本（{@code createFamilyLedger} 和建家庭在同一个用例里），
   * 取不到是数据问题，不是用户的业务错误。
   *
   * @param familyId 家庭的标识
   * @param name 新名称（取家庭的名称）
   * @param now 修改的时刻（和家庭保存的同一个时刻）
   */
  @Transactional
  public void renameFamilyLedger(UUID familyId, String name, Instant now) {
    Ledger ledger =
        ledgers
            .findByFamilyId(familyId)
            .orElseThrow(() -> new IllegalStateException("家庭没有家庭账本：" + familyId));
    Ledger locked =
        ledgers
            .findForUpdate(ledger.getId())
            .orElseThrow(() -> new IllegalStateException("账本不存在：" + ledger.getId()));
    locked.rename(name, now);
    ledgers.save(locked);
  }
}
