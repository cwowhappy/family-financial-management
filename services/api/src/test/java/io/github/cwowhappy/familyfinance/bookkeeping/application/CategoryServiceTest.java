package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.MergeCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryException;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.CategoryPolicyDomainService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 分类应用服务的用例编排（计划 Task 6）：每个公开方法第一行是权限判定、锁在读写之前（F-003 决策 04 的次序， 用 {@code InOrder} 断言， 领域服务用 {@code
 * spy} 包住真实例排进次序）、九个错误码各一条、 批量更新只在标记变了的时候调、合并的次序（改归 → 重算 → 保存， 隐藏在保存之前由捕获的保存实例断言）、 唯一约束的违例翻成 {@code
 * CAT_NAME_DUPLICATE}（CAT-I28）。
 *
 * <p>仓储、{@link LedgerAccessService}、{@link TransactionRepository} 用 Mockito 替身；聚合和 {@link
 * CategoryPolicyDomainService} 用真实的实例（规则本身在领域层，这里只核对编排）。“现在”由固定的时钟给出。
 */
class CategoryServiceTest {

  /** 用例里的“现在”：固定的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-26T18:00:00Z");

  private static final UUID USER = UUID.randomUUID();

  private static final UUID LEDGER = UUID.randomUUID();

  private final CategoryRepository categories = mock(CategoryRepository.class);

  private final TransactionRepository transactions = mock(TransactionRepository.class);

  private final LedgerAccessService ledgerAccess = mock(LedgerAccessService.class);

  /** 领域服务的 spy：包住真实例（规则照常生效），为了用 {@code InOrder} 把检查排进次序。 */
  private final CategoryPolicyDomainService policy = spy(new CategoryPolicyDomainService());

  private CategoryService service;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    service =
        new CategoryService(
            categories, transactions, ledgerAccess, policy, new UuidV7Generator(clock), clock);
    when(categories.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  // ---------------------------------------------------------------- list

  @Test
  @DisplayName("list 判读权限：不带 includeHidden 查状态正常的，带了查全部（设计 2.1 节的编排）")
  void listChecksReadPermissionAndChoosesQueryByFlag() {
    Category dining = presetExpense("餐饮", 1);
    Category hiddenCoffee = customExpense("咖啡", null, 30);
    hiddenCoffee.hide(T0);
    when(categories.findAllByLedgerIdAndStatus(LEDGER, CategoryStatus.ACTIVE))
        .thenReturn(List.of(dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, hiddenCoffee));

    List<CategoryResponse> active = service.list(USER, LEDGER, false);

    verify(ledgerAccess).requireRead(USER, LEDGER);
    assertThat(active).extracting(CategoryResponse::name).containsExactly("餐饮");
    assertThat(active.getFirst().status()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(active.getFirst().isPreset()).isTrue();

    List<CategoryResponse> all = service.list(USER, LEDGER, true);

    verify(ledgerAccess, times(2)).requireRead(USER, LEDGER);
    assertThat(all).extracting(CategoryResponse::name).containsExactly("餐饮", "咖啡");
    assertThat(all.get(1).status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(all.get(1).isPreset()).isFalse();
  }

  // ---------------------------------------------------------------- create

  @Test
  @DisplayName("create 次序：权限判定 → 锁父分类 → 读全账本 → 三项检查 → 保存（决策 04 的编排）")
  void createOrderIsPermissionLockReadChecksSave() {
    Category dining = presetExpense("餐饮", 1);
    when(categories.findAllForUpdate(LEDGER, List.of(dining.getId()))).thenReturn(List.of(dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    CreateCategoryRequest request =
        new CreateCategoryRequest(CategoryType.EXPENSE, "早餐", dining.getId(), null, false, false);

    service.create(USER, LEDGER, request);

    InOrder order = inOrder(ledgerAccess, categories, policy);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(categories).findAllForUpdate(LEDGER, List.of(dining.getId()));
    order.verify(categories).findAllByLedgerId(LEDGER);
    order.verify(policy).checkParent(any(), eq(dining.getId()), any());
    order.verify(policy).checkName(any(), any());
    order.verify(policy).nextSortOrder(any(), any());
    order.verify(categories).save(any(Category.class));
    // 餐饮下面还没有别的下级：挂在它下面的早餐落位的排序是 1
    ArgumentCaptor<Category> saved = ArgumentCaptor.forClass(Category.class);
    verify(categories).save(saved.capture());
    assertThat(saved.getValue().getSortOrder()).isEqualTo(1);
  }

  @Test
  @DisplayName("create 一级分类不锁任何行，排序在保存的实例上是算出来的那个（FS-TXN-02 第 2 步）")
  void createWithoutParentSkipsLockAndLandsComputedSortOrder() {
    Category dining = presetExpense("餐饮", 1);
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    CreateCategoryRequest request =
        new CreateCategoryRequest(CategoryType.EXPENSE, "咖啡", null, null, false, false);

    CategoryResponse response = service.create(USER, LEDGER, request);

    verify(categories, never()).findAllForUpdate(any(), anyCollection());
    // 账本里只有餐饮（一级支出、排序 1）：新建的排在它后面，排序是 2
    assertThat(response.sortOrder()).isEqualTo(2);
    ArgumentCaptor<Category> saved = ArgumentCaptor.forClass(Category.class);
    verify(categories).save(saved.capture());
    assertThat(saved.getValue().getSortOrder()).isEqualTo(2);
    assertThat(saved.getValue().getParentId()).isEmpty();
    assertThat(saved.getValue().getStatus()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(saved.getValue().isPreset()).isFalse();
    assertThat(saved.getValue().getCreatedBy()).contains(USER);
  }

  @Test
  @DisplayName(
      "create 支出分类带被动收入标记：聚合抛 VALIDATION_FAILED 的 passiveIncome/UNEXPECTED，不保存（CAT-I25 的编排）")
  void createRejectsPassiveIncomeOnExpenseBeforeLocking() {
    CreateCategoryRequest request =
        new CreateCategoryRequest(CategoryType.EXPENSE, "咖啡", null, null, true, false);

    assertThatThrownBy(() -> service.create(USER, LEDGER, request))
        .isInstanceOf(DomainException.class)
        .extracting(
            e -> ((DomainException) e).getErrorCode(), e -> ((DomainException) e).getDetails())
        .containsExactly(
            GlobalErrorCode.VALIDATION_FAILED,
            List.of(new ErrorDetail("passiveIncome", "UNEXPECTED", "只有收入分类能标记为被动收入")));
    verify(categories, never()).findAllForUpdate(any(), anyCollection());
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("create 的父分类不在账本里：锁不到之后 checkParent 抛 CAT_PARENT_NOT_USABLE（CAT-I19 的编排）")
  void createWithMissingParentIsNotUsable() {
    UUID missingParent = UUID.randomUUID();
    when(categories.findAllForUpdate(LEDGER, List.of(missingParent))).thenReturn(List.of());
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of());
    CreateCategoryRequest request =
        new CreateCategoryRequest(CategoryType.EXPENSE, "咖啡", missingParent, null, false, false);

    assertThatThrownBy(() -> service.create(USER, LEDGER, request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_PARENT_NOT_USABLE));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("create 重名（同一父分类、同一类型，含预置）：CAT_NAME_DUPLICATE（CAT-I20 第一行的编排）")
  void createWithDuplicateNameIsRejected() {
    Category dining = presetExpense("餐饮", 1);
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining));
    CreateCategoryRequest request =
        new CreateCategoryRequest(CategoryType.EXPENSE, "餐饮", null, null, false, false);

    assertThatThrownBy(() -> service.create(USER, LEDGER, request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_NAME_DUPLICATE));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("CAT-I28：保存时唯一约束被违反，翻成 CAT_NAME_DUPLICATE 的领域异常（不是原样往外抛）")
  void duplicateNameFromUniqueConstraintBecomesCategoryException() {
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of());
    when(categories.save(any()))
        .thenThrow(
            new DataIntegrityViolationException("ux_categories_ledger_id_type_parent_id_name"));
    CreateCategoryRequest request =
        new CreateCategoryRequest(CategoryType.EXPENSE, "咖啡", null, null, false, false);

    assertThatThrownBy(() -> service.create(USER, LEDGER, request))
        .isInstanceOf(CategoryException.class)
        .extracting(e -> ((CategoryException) e).getErrorCode())
        .isEqualTo(CategoryErrorCode.CAT_NAME_DUPLICATE);
  }

  // ---------------------------------------------------------------- update

  @Test
  @DisplayName("update 次序：权限判定 → 锁（本分类，带父分类时一起）→ 读全账本 → 检查 → 批量更新 → 保存（决策 04 的编排）")
  void updateOrderIsPermissionLockReadChecksBatchUpdateSave() {
    Category dining = presetExpense("餐饮", 1);
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, Set.of(coffee.getId(), dining.getId())))
        .thenReturn(List.of(coffee, dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, coffee));
    UpdateCategoryRequest request =
        new UpdateCategoryRequest("咖啡", dining.getId(), null, false, true);

    service.update(USER, LEDGER, coffee.getId(), request);

    InOrder order = inOrder(ledgerAccess, categories, policy, transactions);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(categories).findAllForUpdate(LEDGER, Set.of(coffee.getId(), dining.getId()));
    order.verify(categories).findAllByLedgerId(LEDGER);
    order.verify(policy).checkParent(any(), eq(dining.getId()), any());
    order.verify(policy).checkName(any(), any());
    order.verify(transactions).applyPrincipalAmount(LEDGER, coffee.getId());
    order.verify(categories).save(coffee);
    // 换了父分类，排序取新父分类下的 nextSortOrder：餐饮下面还没有下级，排序是 1
    assertThat(coffee.getSortOrder()).isEqualTo(1);
    assertThat(coffee.getParentId()).contains(dining.getId());
  }

  @Test
  @DisplayName("update 本金往来标记没变：不调批量更新，排序沿用原值（需求 23 的编排）")
  void updateWithoutPrincipalFlowChangeSkipsBatchUpdate() {
    Category dining = presetExpense("餐饮", 1);
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, coffee));
    UpdateCategoryRequest request = new UpdateCategoryRequest("咖啡豆", null, null, false, false);

    CategoryResponse response = service.update(USER, LEDGER, coffee.getId(), request);

    verify(transactions, never()).applyPrincipalAmount(any(), any());
    verify(transactions, never()).clearPrincipalAmount(any(), any());
    assertThat(response.sortOrder()).isEqualTo(30);
    assertThat(response.name()).isEqualTo("咖啡豆");
  }

  @Test
  @DisplayName("update 本金往来标记从真改假：调 clearPrincipalAmount 置空（需求 24 的编排）")
  void updateToFalseCallsClearPrincipalAmount() {
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));
    UpdateCategoryRequest request = new UpdateCategoryRequest("咖啡", null, null, false, false);
    coffee.change(Optional.empty(), 30, "咖啡", Optional.empty(), false, true, T0);

    service.update(USER, LEDGER, coffee.getId(), request);

    verify(transactions).clearPrincipalAmount(LEDGER, coffee.getId());
    verify(transactions, never()).applyPrincipalAmount(any(), any());
    InOrder order = inOrder(transactions, categories);
    order.verify(transactions).clearPrincipalAmount(LEDGER, coffee.getId());
    order.verify(categories).save(coffee);
  }

  @Test
  @DisplayName("update 已隐藏的也能编辑，状态不变（CAT-I42 的编排）")
  void updateHiddenCategoryKeepsStatus() {
    Category coffee = customExpense("咖啡", null, 30);
    coffee.hide(T0);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));
    UpdateCategoryRequest request = new UpdateCategoryRequest("咖啡", null, "coffee", false, true);

    CategoryResponse response = service.update(USER, LEDGER, coffee.getId(), request);

    assertThat(response.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(response.isPrincipalFlow()).isTrue();
    verify(transactions).applyPrincipalAmount(LEDGER, coffee.getId());
  }

  @Test
  @DisplayName("update 分类不在这一账本里：404，什么都不改（CAT-I49 的编排）")
  void updateMissingCategoryIsNotFound() {
    when(categories.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of());

    assertThatThrownBy(() ->
            service.update(
                USER,
                LEDGER,
                UUID.randomUUID(),
                new UpdateCategoryRequest("咖啡", null, null, false, false)))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("update 挂自己：CAT_PARENT_CYCLE，检查在保存之前拦下（CAT-I36 的编排）")
  void updateWithSelfAsParentIsCycle() {
    Category breakfast = customExpense("早餐", null, 1);
    when(categories.findAllForUpdate(LEDGER, List.of(breakfast.getId())))
        .thenReturn(List.of(breakfast));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(breakfast));
    UpdateCategoryRequest request =
        new UpdateCategoryRequest("早餐", breakfast.getId(), null, false, false);

    assertThatThrownBy(() -> service.update(USER, LEDGER, breakfast.getId(), request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_PARENT_CYCLE));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("update 挂自己的下级：CAT_PARENT_CYCLE（CAT-I37 的编排）")
  void updateWithDescendantAsParentIsCycle() {
    Category dining = presetExpense("餐饮", 1);
    Category breakfast = customExpense("早餐", dining.getId(), 1);
    Category soymilk = customExpense("豆浆", breakfast.getId(), 1);
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId(), soymilk.getId())))
        .thenReturn(List.of(dining, soymilk));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, breakfast, soymilk));
    UpdateCategoryRequest request =
        new UpdateCategoryRequest("餐饮", soymilk.getId(), null, false, false);

    assertThatThrownBy(() -> service.update(USER, LEDGER, dining.getId(), request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_PARENT_CYCLE));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("update 带着下级挪到二级下面，下级会到第四级：CAT_DEPTH_EXCEEDED（CAT-I38 的编排）")
  void updateBeyondThreeLevelsIsDepthExceeded() {
    Category traffic = presetExpense("交通", 2);
    Category bus = customExpense("公交", traffic.getId(), 1);
    Category dining = presetExpense("餐饮", 1);
    Category breakfast = customExpense("早餐", dining.getId(), 1);
    Category soymilk = customExpense("豆浆", breakfast.getId(), 1);
    when(categories.findAllForUpdate(LEDGER, Set.of(breakfast.getId(), bus.getId())))
        .thenReturn(List.of(breakfast, bus));
    when(categories.findAllByLedgerId(LEDGER))
        .thenReturn(List.of(dining, breakfast, soymilk, traffic, bus));
    UpdateCategoryRequest request =
        new UpdateCategoryRequest("早餐", bus.getId(), null, false, false);

    assertThatThrownBy(() -> service.update(USER, LEDGER, breakfast.getId(), request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_DEPTH_EXCEEDED));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("update 改名并挪到已有同名分类的父分类下：CAT_NAME_DUPLICATE（CAT-I39 的编排，检查看的是新的值）")
  void updateNameAndParentIntoDuplicateIsRejected() {
    Category dining = presetExpense("餐饮", 1);
    Category breakfast = customExpense("早餐", dining.getId(), 1);
    Category traffic = presetExpense("交通", 2);
    Category shuttle = customExpense("早班车", traffic.getId(), 1);
    when(categories.findAllForUpdate(LEDGER, Set.of(shuttle.getId(), dining.getId())))
        .thenReturn(List.of(shuttle, dining));
    when(categories.findAllByLedgerId(LEDGER))
        .thenReturn(List.of(dining, breakfast, traffic, shuttle));
    UpdateCategoryRequest request =
        new UpdateCategoryRequest("早餐", dining.getId(), null, false, false);

    assertThatThrownBy(() -> service.update(USER, LEDGER, shuttle.getId(), request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_NAME_DUPLICATE));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("update 的新父分类在别的账本：CAT_PARENT_NOT_USABLE（CAT-I40 的编排）")
  void updateWithParentFromOtherLedgerIsNotUsable() {
    Category coffee = customExpense("咖啡", null, 30);
    UUID partTimeInOtherLedger = UUID.randomUUID();
    when(categories.findAllForUpdate(LEDGER, Set.of(coffee.getId(), partTimeInOtherLedger)))
        .thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));
    UpdateCategoryRequest request =
        new UpdateCategoryRequest("咖啡", partTimeInOtherLedger, null, false, false);

    assertThatThrownBy(() -> service.update(USER, LEDGER, coffee.getId(), request))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_PARENT_NOT_USABLE));
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("CAT-I28 的编辑侧：保存时唯一约束被违反，也翻成 CAT_NAME_DUPLICATE（设计 1.6 节）")
  void updateDuplicateNameFromUniqueConstraintBecomesCategoryException() {
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));
    when(categories.save(any()))
        .thenThrow(
            new DataIntegrityViolationException("ux_categories_ledger_id_type_parent_id_name"));
    UpdateCategoryRequest request = new UpdateCategoryRequest("咖啡豆", null, null, false, false);

    assertThatThrownBy(() -> service.update(USER, LEDGER, coffee.getId(), request))
        .isInstanceOf(CategoryException.class)
        .extracting(e -> ((CategoryException) e).getErrorCode())
        .isEqualTo(CategoryErrorCode.CAT_NAME_DUPLICATE);
  }

  // ---------------------------------------------------------------- hide、unhide

  @Test
  @DisplayName("hide 次序：权限判定 → 锁 → 读全账本 → checkNoActiveChildren → 保存（决策 04 的编排）")
  void hideOrderIsPermissionLockCheckSave() {
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));

    CategoryResponse response = service.hide(USER, LEDGER, coffee.getId());

    InOrder order = inOrder(ledgerAccess, categories, policy);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(categories).findAllForUpdate(LEDGER, List.of(coffee.getId()));
    order.verify(categories).findAllByLedgerId(LEDGER);
    order.verify(policy).checkNoActiveChildren(eq(coffee), any());
    order.verify(categories).save(coffee);
    assertThat(response.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(response.id()).isEqualTo(coffee.getId());
  }

  @Test
  @DisplayName("hide 有状态正常的下级：CAT_HAS_CHILDREN（CAT-I60 的编排）")
  void hideWithActiveChildIsRejected() {
    Category dining = presetExpense("餐饮", 1);
    Category breakfast = customExpense("早餐", dining.getId(), 1);
    when(categories.findAllForUpdate(LEDGER, List.of(dining.getId()))).thenReturn(List.of(dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, breakfast));

    assertThatThrownBy(() -> service.hide(USER, LEDGER, dining.getId()))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_HAS_CHILDREN);
              assertThat(e.getMessage()).contains("先处理下级");
            });
    assertThat(dining.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("hide 不在路径里的账本或不存在：404（CAT-I57 的编排）")
  void hideMissingCategoryIsNotFound() {
    when(categories.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of());

    assertThatThrownBy(() -> service.hide(USER, LEDGER, UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
  }

  @Test
  @DisplayName("unhide 父分类已隐藏：CAT_PARENT_HIDDEN，消息写明先取消隐藏父分类（CAT-I74 的编排）")
  void unhideWithHiddenParentIsRejected() {
    Category dining = presetExpense("餐饮", 1);
    Category breakfast = customExpense("早餐", dining.getId(), 1);
    dining.hide(T0);
    breakfast.hide(T0);
    when(categories.findAllForUpdate(LEDGER, List.of(breakfast.getId())))
        .thenReturn(List.of(breakfast));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, breakfast));

    assertThatThrownBy(() -> service.unhide(USER, LEDGER, breakfast.getId()))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_PARENT_HIDDEN);
              assertThat(e.getMessage()).contains("先取消隐藏父分类");
            });
    assertThat(breakfast.getStatus()).isEqualTo(CategoryStatus.HIDDEN);
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("unhide 一级分类不看父分类，恢复后状态正常（CAT-I73 的编排）")
  void unhideTopLevelCategorySucceeds() {
    Category coffee = customExpense("咖啡", null, 30);
    coffee.hide(T0);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));

    CategoryResponse response = service.unhide(USER, LEDGER, coffee.getId());

    verify(policy).checkParentActive(eq(coffee), any());
    assertThat(response.status()).isEqualTo(CategoryStatus.ACTIVE);
    verify(categories).save(coffee);
  }

  // ---------------------------------------------------------------- merge

  @Test
  @DisplayName("merge 次序：权限判定 → 锁来源和目标 → 读全账本 → 两项检查 → 改归 → 重算 → 保存，保存的实例已隐藏（设计 1.2 节的编排）")
  void mergeOrderIsRecategorizeApplyHideSave() {
    Category dining = presetExpense("餐饮", 1);
    dining.change(Optional.empty(), 1, "餐饮", Optional.empty(), false, true, T0);
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, Set.of(coffee.getId(), dining.getId())))
        .thenReturn(List.of(coffee, dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, coffee));

    CategoryResponse response =
        service.merge(USER, LEDGER, coffee.getId(), new MergeCategoryRequest(dining.getId()));

    InOrder order = inOrder(ledgerAccess, categories, policy, transactions);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(categories).findAllForUpdate(LEDGER, Set.of(coffee.getId(), dining.getId()));
    order.verify(categories).findAllByLedgerId(LEDGER);
    order.verify(policy).checkNoActiveChildren(eq(coffee), any());
    order.verify(policy).checkMergeTarget(eq(coffee), eq(dining), any());
    order.verify(transactions).recategorize(LEDGER, coffee.getId(), dining.getId());
    order.verify(transactions).applyPrincipalAmount(LEDGER, dining.getId());
    order.verify(categories).save(coffee);
    // 隐藏没有单独的替身可排进 InOrder（hide 是聚合上的方法）：捕获保存的实例，状态已经是 HIDDEN 就证明隐藏发生在保存之前
    ArgumentCaptor<Category> saved = ArgumentCaptor.forClass(Category.class);
    verify(categories).save(saved.capture());
    assertThat(saved.getValue()).isSameAs(coffee);
    assertThat(saved.getValue().getStatus()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(response.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(response.id()).isEqualTo(coffee.getId());
  }

  @Test
  @DisplayName("merge 目标不带本金往来标记：按目标的标记置空（CAT-I83 里目标没标记的情形）")
  void mergeToTargetWithoutPrincipalFlowClears() {
    Category dining = presetExpense("餐饮", 1);
    Category coffee = customExpense("咖啡", null, 30);
    coffee.change(Optional.empty(), 30, "咖啡", Optional.empty(), false, true, T0);
    when(categories.findAllForUpdate(LEDGER, Set.of(coffee.getId(), dining.getId())))
        .thenReturn(List.of(coffee, dining));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, coffee));

    service.merge(USER, LEDGER, coffee.getId(), new MergeCategoryRequest(dining.getId()));

    verify(transactions).clearPrincipalAmount(LEDGER, dining.getId());
    verify(transactions, never()).applyPrincipalAmount(any(), any());
  }

  @Test
  @DisplayName("merge 有状态正常的下级：CAT_HAS_CHILDREN，在改归之前拦下（CAT-I90 的编排）")
  void mergeWithActiveChildIsRejected() {
    Category dining = presetExpense("餐饮", 1);
    Category breakfast = customExpense("早餐", dining.getId(), 1);
    Category traffic = presetExpense("交通", 2);
    when(categories.findAllForUpdate(LEDGER, Set.of(dining.getId(), traffic.getId())))
        .thenReturn(List.of(dining, traffic));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(dining, breakfast, traffic));

    assertThatThrownBy(() ->
            service.merge(USER, LEDGER, dining.getId(), new MergeCategoryRequest(traffic.getId())))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_HAS_CHILDREN));
    verify(transactions, never()).recategorize(any(), any(), any());
    verify(categories, never()).save(any());
  }

  @Test
  @DisplayName("merge 目标不在账本里（别的账本的、随机的）：CAT_MERGE_TARGET_INVALID（CAT-I89 的编排）")
  void mergeWithTargetOutsideLedgerIsInvalid() {
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));

    assertThatThrownBy(() ->
            service.merge(
                USER, LEDGER, coffee.getId(), new MergeCategoryRequest(UUID.randomUUID())))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_MERGE_TARGET_INVALID));
    verify(transactions, never()).recategorize(any(), any(), any());
  }

  @Test
  @DisplayName("merge 目标类型不一致：CAT_MERGE_TARGET_INVALID，消息写明类型不一致（CAT-I85 的编排）")
  void mergeWithTypeMismatchIsInvalid() {
    Category salary = presetIncome("工资收入", 1);
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, Set.of(coffee.getId(), salary.getId())))
        .thenReturn(List.of(coffee, salary));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(salary, coffee));

    assertThatThrownBy(() ->
            service.merge(USER, LEDGER, coffee.getId(), new MergeCategoryRequest(salary.getId())))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> {
              assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_MERGE_TARGET_INVALID);
              assertThat(e.getMessage()).contains("类型不一致");
            });
    verify(transactions, never()).recategorize(any(), any(), any());
  }

  @Test
  @DisplayName("merge 目标已隐藏：CAT_MERGE_TARGET_INVALID（CAT-I88 的编排）")
  void mergeWithHiddenTargetIsInvalid() {
    Category pet = presetExpense("宠物", 25);
    pet.hide(T0);
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, Set.of(coffee.getId(), pet.getId())))
        .thenReturn(List.of(coffee, pet));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(pet, coffee));

    assertThatThrownBy(() ->
            service.merge(USER, LEDGER, coffee.getId(), new MergeCategoryRequest(pet.getId())))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e ->
                assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_MERGE_TARGET_INVALID));
    verify(transactions, never()).recategorize(any(), any(), any());
  }

  @Test
  @DisplayName("merge 来源不在路径里的账本或不存在：404（CAT-I82 的编排）")
  void mergeWithMissingSourceIsNotFound() {
    when(categories.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of());

    assertThatThrownBy(() ->
            service.merge(
                USER, LEDGER, UUID.randomUUID(), new MergeCategoryRequest(UUID.randomUUID())))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
  }

  // ---------------------------------------------------------------- delete

  @Test
  @DisplayName("delete 次序：权限判定 → 锁 → 预置的拦下 → 读全账本 → checkNoChildren → 查交易 → 删除（设计 1.2 节的编排）")
  void deleteOrderIsLockChecksDelete() {
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));
    when(transactions.existsByCategory(LEDGER, coffee.getId())).thenReturn(false);

    service.delete(USER, LEDGER, coffee.getId());

    InOrder order = inOrder(ledgerAccess, categories, policy, transactions);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(categories).findAllForUpdate(LEDGER, List.of(coffee.getId()));
    order.verify(categories).findAllByLedgerId(LEDGER);
    order.verify(policy).checkNoChildren(eq(coffee), any());
    order.verify(transactions).existsByCategory(LEDGER, coffee.getId());
    order.verify(categories).delete(coffee);
  }

  @Test
  @DisplayName("delete 预置分类：CAT_PRESET（CAT-I102 的编排）")
  void deletePresetCategoryIsRejected() {
    Category pet = presetExpense("宠物", 25);
    when(categories.findAllForUpdate(LEDGER, List.of(pet.getId()))).thenReturn(List.of(pet));

    assertThatThrownBy(() -> service.delete(USER, LEDGER, pet.getId()))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_PRESET));
    verify(categories, never()).delete(any());
    // 预置的拦在读全账本之前：不用再查下级和交易
    verify(categories, never()).findAllByLedgerId(any());
    verify(transactions, never()).existsByCategory(any(), any());
  }

  @Test
  @DisplayName("delete 有下级（任何状态）：CAT_HAS_CHILDREN（CAT-I103 的编排）")
  void deleteWithChildIsRejected() {
    Category tea = customExpense("茶", null, 31);
    Category leaf = customExpense("茶叶", tea.getId(), 1);
    leaf.hide(T0);
    when(categories.findAllForUpdate(LEDGER, List.of(tea.getId()))).thenReturn(List.of(tea));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(tea, leaf));
    when(transactions.existsByCategory(LEDGER, tea.getId())).thenReturn(false);

    assertThatThrownBy(() -> service.delete(USER, LEDGER, tea.getId()))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_HAS_CHILDREN));
    verify(categories, never()).delete(any());
    verify(transactions, never()).existsByCategory(any(), any());
  }

  @Test
  @DisplayName("delete 名下有交易（含已删除未清除的）：CAT_HAS_TRANSACTIONS（CAT-I101 的编排）")
  void deleteWithTransactionsIsRejected() {
    Category coffee = customExpense("咖啡", null, 30);
    when(categories.findAllForUpdate(LEDGER, List.of(coffee.getId()))).thenReturn(List.of(coffee));
    when(categories.findAllByLedgerId(LEDGER)).thenReturn(List.of(coffee));
    when(transactions.existsByCategory(LEDGER, coffee.getId())).thenReturn(true);

    assertThatThrownBy(() -> service.delete(USER, LEDGER, coffee.getId()))
        .isInstanceOfSatisfying(
            CategoryException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(CategoryErrorCode.CAT_HAS_TRANSACTIONS));
    verify(categories, never()).delete(any());
  }

  @Test
  @DisplayName("delete 不在路径里的账本或不存在：404（CAT-I104 的编排）")
  void deleteMissingCategoryIsNotFound() {
    when(categories.findAllForUpdate(eq(LEDGER), anyCollection())).thenReturn(List.of());

    assertThatThrownBy(() -> service.delete(USER, LEDGER, UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
  }

  // ---------------------------------------------------------------- 造数的辅助

  /** 预置的支出分类（从种子行复制的形状）：一级、没有图标、创建人为空。 */
  private static Category presetExpense(String name, int sortOrder) {
    return Category.copyOfTemplate(
        UUID.randomUUID(),
        LEDGER,
        new CategoryTemplateView(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            CategoryType.EXPENSE,
            name,
            false,
            false,
            sortOrder),
        T0);
  }

  /** 预置的收入分类。 */
  private static Category presetIncome(String name, int sortOrder) {
    return Category.copyOfTemplate(
        UUID.randomUUID(),
        LEDGER,
        new CategoryTemplateView(
            UUID.fromString("00000000-0000-0000-0000-000000000001"),
            CategoryType.INCOME,
            name,
            false,
            false,
            sortOrder),
        T0);
  }

  /** 自定义的分类（照 {@code Category.create} 的形状）：一级时父分类传空。 */
  private static Category customExpense(String name, UUID parentId, int sortOrder) {
    return Category.create(
        UUID.randomUUID(),
        LEDGER,
        CategoryType.EXPENSE,
        name,
        Optional.ofNullable(parentId),
        Optional.empty(),
        false,
        false,
        USER,
        sortOrder,
        T0);
  }
}
