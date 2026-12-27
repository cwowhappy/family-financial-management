package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.MergeCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryException;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.CategoryPolicyDomainService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 分类的应用服务（FS-TXN-02、FS-SET-02，设计 1.2 节）：列表、新增、编辑、隐藏、取消隐藏、合并和删除。
 *
 * <p>每个公开方法第一行都过 {@link LedgerAccessService} 的统一校验（GR-02、GR-03；设计 2.5 节）： 读的用 {@code READ}，写的用
 * {@code MANAGE_CATEGORY}，账本不存在或不是自己的都是 403。事务的边界在公开方法上（代码规范 3.8）。
 *
 * <p>凡是写分类的，先锁涉及的分类的行（本分类、父分类、合并的目标，{@link CategoryRepository#findAllForUpdate}， 按标识从小到大；设计 1.5
 * 节，决策 04），锁完再读、再检查、再改——隐藏前“没有状态正常的下级”、合并前“目标不是它的下级”、删除前“名下没有交易” 这些规则要看到同一时刻的状态才成立。
 * 批量重算名下交易的本金金额（设计 1.4 节）在保存之前调：批量更新绕过持久化上下文，这个事务里不读交易的聚合。
 *
 * <p>账本内不重名靠 {@code ux_categories_ledger_id_type_parent_id_name} 兜底：先 {@code checkName} 查一遍，
 * 保存时唯一约束被违反也翻成 {@code CAT_NAME_DUPLICATE}（照 {@code AccountService} 处理 {@code ACT_NAME_DUPLICATE}
 * 的写法； 设计 1.6 节）。
 */
@Service
public class CategoryService {

  private final CategoryRepository categories;

  private final TransactionRepository transactions;

  private final LedgerAccessService ledgerAccess;

  private final CategoryPolicyDomainService policy;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public CategoryService(
      CategoryRepository categories,
      TransactionRepository transactions,
      LedgerAccessService ledgerAccess,
      CategoryPolicyDomainService policy,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.categories = categories;
    this.transactions = transactions;
    this.ledgerAccess = ledgerAccess;
    this.policy = policy;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 分类的列表（设计 2.1 节的 {@code GET /categories}）：默认只给状态正常的（记账表单的分类选项，BR-09）， 带了 {@code includeHidden}
   * 连已隐藏的一起返回（管理页用）。排序是仓储排好的：收入在前、支出在后， 同一类型里按 {@code sortOrder}、再按标识；层级由前端按 {@code parentId} 组成树。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param ledgerId 归属的账本，从路径里取
   * @param includeHidden 列表里含不含已隐藏的分类
   * @return 分类，按类型和排序排好
   */
  @Transactional(readOnly = true)
  public List<CategoryResponse> list(UUID userId, UUID ledgerId, boolean includeHidden) {
    ledgerAccess.requireRead(userId, ledgerId);
    List<Category> found =
        includeHidden
            ? categories.findAllByLedgerId(ledgerId)
            : categories.findAllByLedgerIdAndStatus(ledgerId, CategoryStatus.ACTIVE);
    return found.stream().map(CategoryResponse::of).toList();
  }

  /**
   * 新增一个自定义分类（FS-TXN-02 处理逻辑第 2 步，CAT-I13 到 I27）：有父分类时先锁它的行（锁不到的时候 {@code checkParent} 会按不在账本里拦下），
   * 再读全账本的分类给 {@code checkParent}、{@code checkName}、{@code nextSortOrder}（重名不分状态）， 排序取同类型、同父分类的最大值加
   * 1（新建的排在最后）。
   *
   * <p>三项检查都要一个分类的实例（看它的类型和标识），排序又要检查完才算得出—— 先用占位的排序构造实例（聚合在这里拦名称和“支出带被动收入”），检查过后用 {@code change}
   * 落位再保存。 “支出分类不能带被动收入标记”由聚合的 {@code create} 拦（VALIDATION_FAILED 的
   * passiveIncome/UNEXPECTED），应用服务不另判一遍。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param request 请求
   * @return 201，建好的分类
   */
  @Transactional
  public CategoryResponse create(UUID userId, UUID ledgerId, CreateCategoryRequest request) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Instant now = Instant.now(clock);
    Category category =
        Category.create(
            idGenerator.next(),
            ledgerId,
            request.type(),
            request.name(),
            Optional.ofNullable(request.parentId()),
            Optional.ofNullable(request.icon()),
            request.passiveIncomeOrDefault(),
            request.principalFlowOrDefault(),
            userId,
            0,
            now);
    lockParentForWrite(ledgerId, request.parentId());
    List<Category> ledgerCategories = categories.findAllByLedgerId(ledgerId);
    policy.checkParent(category, request.parentId(), ledgerCategories);
    policy.checkName(category, ledgerCategories);
    int sortOrder = policy.nextSortOrder(category, ledgerCategories);
    category.change(
        Optional.ofNullable(request.parentId()),
        sortOrder,
        request.name(),
        Optional.ofNullable(request.icon()),
        request.passiveIncomeOrDefault(),
        request.principalFlowOrDefault(),
        now);
    try {
      return CategoryResponse.of(categories.save(category));
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发新建同一个名称，恰好一个成功，另一个走到这里（照 AccountService 的写法）
      throw duplicateName();
    }
  }

  /**
   * 编辑分类（FS-TXN-02 处理逻辑第 3 步，CAT-I34 到 I49）：锁本分类（请求里带了父分类、且和本分类不同就一起锁，按标识排序）， 已隐藏的也能编辑（验收
   * 10），整体替换——没带的父分类、图标等于清掉（CAT-I41 的提升为一级）。 检查看的是新的值（CAT-I39 的改名加挪动要当场拦）：先在只用于检查的候选实例上落位新的值，
   * 过了检查再改真正的实例（真正的实例和全账本的列表是同一批受管实例，先改它会把检查和算排序带歪）。 父分类没变排序沿用原值，变了取新父分类下的 {@code
   * nextSortOrder}（排在最后）。
   *
   * <p>本金往来标记变了之后重算名下交易的本金金额（设计 1.4 节；需求 23、24）：变成真调 {@code applyPrincipalAmount}（本金金额等于金额）， 变成假调
   * {@code clearPrincipalAmount}（置空）；没变不调。被动收入没有落库的字段，不用重算。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @param request 请求
   * @return 改后的分类
   */
  @Transactional
  public CategoryResponse update(
      UUID userId, UUID ledgerId, UUID categoryId, UpdateCategoryRequest request) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Instant now = Instant.now(clock);
    Category category = lockCategoryForWrite(ledgerId, categoryId, request.parentId());
    boolean wasPrincipalFlow = category.isPrincipalFlow();
    boolean parentChanged = !category.getParentId().equals(Optional.ofNullable(request.parentId()));
    List<Category> ledgerCategories = categories.findAllByLedgerId(ledgerId);
    // 检查看的是请求里的新值（CAT-I39 的改名加挪动要当场拦）：先在一个只用于检查的候选实例上落位新的值，
    // 过了检查再改真正的实例——锁住的实例和全账本的列表是同一个持久化上下文里的同一批实例，
    // 先改真正的实例会把 checkName、nextSortOrder 带歪（算排序时会数到自己头上还没有落位的旧值）
    Category candidate =
        Category.create(
            categoryId,
            ledgerId,
            category.getType(),
            request.name(),
            Optional.ofNullable(request.parentId()),
            Optional.ofNullable(request.icon()),
            request.passiveIncomeOrDefault(),
            request.principalFlowOrDefault(),
            userId,
            0,
            now);
    policy.checkParent(candidate, request.parentId(), ledgerCategories);
    policy.checkName(candidate, ledgerCategories);
    int sortOrder =
        parentChanged ? policy.nextSortOrder(candidate, ledgerCategories) : category.getSortOrder();
    category.change(
        Optional.ofNullable(request.parentId()),
        sortOrder,
        request.name(),
        Optional.ofNullable(request.icon()),
        request.passiveIncomeOrDefault(),
        request.principalFlowOrDefault(),
        now);
    recalculatePrincipalAmount(
        ledgerId, categoryId, wasPrincipalFlow, request.principalFlowOrDefault());
    try {
      categories.save(category);
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发把名称改成另一个分类的名称，翻成 CAT_NAME_DUPLICATE（照 create 的写法）
      throw duplicateName();
    }
    return CategoryResponse.of(category);
  }

  /**
   * 隐藏分类（FS-TXN-02 处理逻辑第 4 步，CAT-I58 到 I62）：先锁本分类再检查（设计 1.5 节）—— 还有状态正常的下级时拦下（CAT_HAS_CHILDREN，
   * 已隐藏的下级不拦）。已隐藏的再隐藏不做任何事（幂等）。 隐藏后不出现在记账的分类选择里，引用它的历史交易不受影响。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @return 已隐藏的分类
   */
  @Transactional
  public CategoryResponse hide(UUID userId, UUID ledgerId, UUID categoryId) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Category category = lockCategoryForWrite(ledgerId, categoryId, null);
    policy.checkNoActiveChildren(category, categories.findAllByLedgerId(ledgerId));
    category.hide(Instant.now(clock));
    categories.save(category);
    return CategoryResponse.of(category);
  }

  /**
   * 取消隐藏（FS-SET-02 处理逻辑第 5 步，CAT-I73 到 I76）：先锁本分类——父分类还是已隐藏时拦下（CAT_PARENT_HIDDEN，
   * 一级分类不看）。已正常的再恢复不做任何事（幂等）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @return 恢复后的分类
   */
  @Transactional
  public CategoryResponse unhide(UUID userId, UUID ledgerId, UUID categoryId) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Category category = lockCategoryForWrite(ledgerId, categoryId, null);
    policy.checkParentActive(category, categories.findAllByLedgerId(ledgerId));
    category.unhide(Instant.now(clock));
    categories.save(category);
    return CategoryResponse.of(category);
  }

  /**
   * 合并分类（FS-TXN-02 处理逻辑第 5 步，CAT-I83 到 I93）：锁来源和目标（一个集合、按标识排序），
   * 来源还有状态正常的下级时拦下（CAT_HAS_CHILDREN），目标要在这个账本里、状态正常、类型一致、不是来源自己或它的下级 （CAT_MERGE_TARGET_INVALID，用例
   * CAT-I89：别的账本的标识和随机的标识都是这个码）。
   *
   * <p>编排照设计 1.2 节：先把来源名下的交易改归目标（{@code recategorize}，含已删除未清除的），再按目标的标记重算它们的本金金额，
   * 最后把来源隐藏、保存；返回来源（已隐藏）。 批量更新绕过持久化上下文，这个事务里不把交易的聚合当成最新的来读（{@code
   * TransactionRepository#recategorize} 的约定）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param categoryId 来源分类的标识，从路径里取
   * @param request 请求（目标的标识）
   * @return 来源分类（已隐藏）
   */
  @Transactional
  public CategoryResponse merge(
      UUID userId, UUID ledgerId, UUID categoryId, MergeCategoryRequest request) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Set<UUID> lockIds = new HashSet<>(List.of(categoryId, request.targetId()));
    List<Category> locked = categories.findAllForUpdate(ledgerId, lockIds);
    Category source = byId(locked, categoryId).orElseThrow(() -> notFound(categoryId));
    // 目标取不到（别的账本的、不存在的）不在这里 404：照用例 CAT-I89 是 CAT_MERGE_TARGET_INVALID，由 checkMergeTarget 拦
    Category target = byId(locked, request.targetId()).orElse(null);
    List<Category> ledgerCategories = categories.findAllByLedgerId(ledgerId);
    policy.checkNoActiveChildren(source, ledgerCategories);
    policy.checkMergeTarget(source, target, ledgerCategories);
    transactions.recategorize(ledgerId, source.getId(), target.getId());
    if (target.isPrincipalFlow()) {
      transactions.applyPrincipalAmount(ledgerId, target.getId());
    } else {
      transactions.clearPrincipalAmount(ledgerId, target.getId());
    }
    source.hide(Instant.now(clock));
    categories.save(source);
    return CategoryResponse.of(source);
  }

  /**
   * 删除分类（FS-TXN-02 处理逻辑第 6 步，CAT-I100 到 I105）：先锁本分类；预置的、有下级的（任何状态）、名下有交易的（含已删除未清除的） 都拒绝，各自的错误码（设计
   * 2.4 节）。删除是物理删除；删掉之后名称可以再用（CAT-I105）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param categoryId 分类的标识，从路径里取
   */
  @Transactional
  public void delete(UUID userId, UUID ledgerId, UUID categoryId) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Category category = lockCategoryForWrite(ledgerId, categoryId, null);
    if (category.isPreset()) {
      throw new CategoryException(CategoryErrorCode.CAT_PRESET, "预置的分类不能删除，可以把它隐藏起来不用");
    }
    policy.checkNoChildren(category, categories.findAllByLedgerId(ledgerId));
    if (transactions.existsByCategory(ledgerId, categoryId)) {
      throw new CategoryException(
          CategoryErrorCode.CAT_HAS_TRANSACTIONS, "这个分类名下还有交易，先把交易删除或改到别的分类再删除");
    }
    categories.delete(category);
  }

  /**
   * 写路径上锁本分类；{@code requestedParentId} 是请求里带的父分类（可空）——带了且和本分类不同就一起锁（换了父分类要挂到它下面）， 由仓储按标识从小到大拿锁（设计
   * 1.5 节）。从锁住的行里取本分类，取不到是 404（设计 2.5 节：不在路径里的账本或不存在）。
   */
  private Category lockCategoryForWrite(UUID ledgerId, UUID categoryId, UUID requestedParentId) {
    Collection<UUID> lockIds =
        requestedParentId == null || requestedParentId.equals(categoryId)
            ? List.of(categoryId)
            : Set.of(categoryId, requestedParentId);
    return byId(categories.findAllForUpdate(ledgerId, lockIds), categoryId)
        .orElseThrow(() -> notFound(categoryId));
  }

  /** 新增时锁父分类的行（有父分类才锁；锁不到没关系，{@code checkParent} 会按不在账本里拦下）。 */
  private void lockParentForWrite(UUID ledgerId, UUID parentId) {
    if (parentId != null) {
      categories.findAllForUpdate(ledgerId, List.of(parentId));
    }
  }

  /** 本金往来标记变了才重算（需求 23、24）：变成真把名下交易的本金金额置成等于金额，变成假置空。 */
  private void recalculatePrincipalAmount(
      UUID ledgerId, UUID categoryId, boolean wasPrincipalFlow, boolean principalFlow) {
    if (wasPrincipalFlow == principalFlow) {
      return;
    }
    if (principalFlow) {
      transactions.applyPrincipalAmount(ledgerId, categoryId);
    } else {
      transactions.clearPrincipalAmount(ledgerId, categoryId);
    }
  }

  /** 锁住的行里按标识找分类。 */
  private static Optional<Category> byId(List<Category> locked, UUID id) {
    return locked.stream().filter(category -> category.getId().equals(id)).findFirst();
  }

  /** 名称重复的异常（设计 1.6 节：先查重、唯一索引兜底，两处同一个码）。 */
  private static CategoryException duplicateName() {
    return new CategoryException(CategoryErrorCode.CAT_NAME_DUPLICATE, "同一个父分类下已经有同名的分类，换一个名称");
  }

  /** 分类不在路径里的账本：404，响应里没有任何数据（设计 2.5 节；照 AccountService.notFound 的写法）。 */
  private static DomainException notFound(UUID categoryId) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, "分类不存在：" + categoryId);
  }
}
