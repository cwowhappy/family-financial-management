package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 分类的跨聚合规则（设计 1.2 节的领域服务）。用例是 CAT-U05 到 CAT-U13，见 test-cases/分类与标签.md。
 *
 * <p>纯单元：账本的分类由测试一次造出来整份传入（和服务一样不查库）。每个用例的造数写在各自的表驱动数据源或方法里，互不依赖。
 */
class CategoryPolicyDomainServiceTest {

  private static final CategoryPolicyDomainService SERVICE = new CategoryPolicyDomainService();

  /** 用例里的账本 P。 */
  private static final UUID LEDGER_P = UUID.randomUUID();

  /** 别的账本 Q：跨账本的标识用。 */
  private static final UUID LEDGER_Q = UUID.randomUUID();

  /** 用例里的时刻，造分类时的创建时间。 */
  private static final Instant NOW = Instant.parse("2026-06-01T00:00:00Z");

  /** 别的账本里的分类的标识：不在账本 P 的分类列表里。 */
  private static final UUID OTHER_LEDGER_CATEGORY_ID = UUID.randomUUID();

  @ParameterizedTest(name = "{0}")
  @MethodSource("parentsThatAreNotUsable")
  @DisplayName("挂父分类：不在账本里或类型不一致、成环、挂上去之后超过三级（含带着下级挪动）被拦下，三级以内的可以")
  void checkParentRejectsInvalidParents(
      String description, ThrowingCallable check, CategoryErrorCode expectedErrorCode) {
    // CAT-U05（FS-TXN-02 处理逻辑第 3 步、异常第 1、2 条；验收 3、8）：抛错的行断言错误码，通过的行不抛
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown -> assertThat(thrown.getErrorCode()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> parentsThatAreNotUsable() {
    // CAT-U05 的账本：一级支出 餐饮、交通；餐饮下二级 早餐；早餐下三级 豆浆；交通下二级 公交；一级收入 工资收入
    Category dining = customExpense("餐饮", null);
    Category commute = customExpense("交通", null);
    Category breakfast = customExpense("早餐", dining.getId());
    Category soymilk = customExpense("豆浆", breakfast.getId());
    Category bus = customExpense("公交", commute.getId());
    Category salary = customIncome("工资收入");
    List<Category> ledger = List.of(dining, commute, breakfast, soymilk, bus, salary);
    return Stream.of(
        arguments(
            "父分类是第三级 豆浆，再挂就超过三级",
            (ThrowingCallable)
                () -> SERVICE.checkParent(newExpenseDraft(), soymilk.getId(), ledger),
            CategoryErrorCode.CAT_DEPTH_EXCEEDED),
        arguments(
            "父分类是收入分类 工资收入，类型不一致",
            (ThrowingCallable) () -> SERVICE.checkParent(newExpenseDraft(), salary.getId(), ledger),
            CategoryErrorCode.CAT_PARENT_NOT_USABLE),
        arguments(
            "父分类是别的账本的标识",
            (ThrowingCallable) () -> SERVICE.checkParent(newExpenseDraft(), inLedgerQ(), ledger),
            CategoryErrorCode.CAT_PARENT_NOT_USABLE),
        arguments(
            "父分类是不存在的标识",
            (ThrowingCallable)
                () -> SERVICE.checkParent(newExpenseDraft(), UUID.randomUUID(), ledger),
            CategoryErrorCode.CAT_PARENT_NOT_USABLE),
        arguments(
            "把 早餐 的父分类改成 早餐 自己",
            (ThrowingCallable) () -> SERVICE.checkParent(breakfast, breakfast.getId(), ledger),
            CategoryErrorCode.CAT_PARENT_CYCLE),
        arguments(
            "把 餐饮 的父分类改成它的下级 豆浆",
            (ThrowingCallable) () -> SERVICE.checkParent(dining, soymilk.getId(), ledger),
            CategoryErrorCode.CAT_PARENT_CYCLE),
        arguments(
            "挂在二级 早餐 下面：正好三级，通过",
            (ThrowingCallable)
                () -> SERVICE.checkParent(newExpenseDraft(), breakfast.getId(), ledger),
            null),
        arguments(
            "挂在一级 餐饮 下面：二级，通过",
            (ThrowingCallable) () -> SERVICE.checkParent(newExpenseDraft(), dining.getId(), ledger),
            null),
        arguments(
            "把 早餐（下有三级 豆浆）的父改成 二级 公交：挂上去之后 豆浆 就是第四级",
            (ThrowingCallable) () -> SERVICE.checkParent(breakfast, bus.getId(), ledger),
            CategoryErrorCode.CAT_DEPTH_EXCEEDED),
        arguments(
            "把 早餐（下有三级 豆浆）的父改成 一级 交通：通过，豆浆 变成第三级",
            (ThrowingCallable) () -> SERVICE.checkParent(breakfast, commute.getId(), ledger),
            null));
  }

  @Test
  @DisplayName("挂成一级：父分类为空时不做深度的判断，带着下级提升为一级也可以（CAT-U05a）")
  void checkParentAllowsMovingToTopLevel() {
    // CAT-U05a（FS-TXN-02 处理逻辑第 3 步；验收 8）：newParentId 为空是挂成一级（CAT-I41 提升为一级的口径），
    // 没有父分类可查，也不做深度的判断——挂在一级的位置上，下级跟着上移，不会超过三级
    Category dining = customExpense("餐饮", null);
    Category breakfast = customExpense("早餐", dining.getId());
    Category soymilk = customExpense("豆浆", breakfast.getId());
    List<Category> ledger = List.of(dining, breakfast, soymilk);

    assertThatCode(() -> SERVICE.checkParent(breakfast, null, ledger)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("挂父分类：父分类已隐藏时拦下（CAT_PARENT_NOT_USABLE），状态正常的通过（F3-U02）")
  void checkParentRejectsHiddenParentAndAllowsActiveOne() {
    // F3-U02（决策 17；F-003 测试与验收遗留第 4 条）：父分类除了在同一个账本里、类型一致之外，
    // 还要状态是正常的。已隐藏的 咖啡 不满足，和“不在账本里、类型不一致”同一个码，靠消息区分（决策 11）；正常的 早茶 通过
    Category coffee = customExpense("咖啡", null);
    coffee.hide(NOW);
    Category morningTea = customExpense("早茶", null);
    List<Category> ledger = List.of(coffee, morningTea);

    assertThatThrownBy(() -> SERVICE.checkParent(newExpenseDraft(), coffee.getId(), ledger))
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(CategoryErrorCode.CAT_PARENT_NOT_USABLE));
    assertThatCode(() -> SERVICE.checkParent(newExpenseDraft(), morningTea.getId(), ledger))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("父链成环的造数（写路径造不出，防御）：层级、子树高度和下级的检查都停得住，不死循环")
  void traversalsStopOnCyclicParentChain() {
    // 防御性的保护（评审修复提出）：depthOf、isDescendantOf 和子树高度都带着“访问过的标识”集合，
    // 父链成环的数据走到访问过的地方就停。有 checkParent 把守的写路径造不出环，
    // 这里用 change 在内存里拼出 甲↔乙 的环来验证三个遍历都不死循环、给出有限的结果
    Category one = customExpense("甲", null);
    Category two = customExpense("乙", null);
    Category three = customExpense("丙", null);
    Category four = customExpense("丁", null);
    one.change(Optional.of(two.getId()), 1, one.getName(), Optional.empty(), false, false, NOW);
    two.change(Optional.of(one.getId()), 1, two.getName(), Optional.empty(), false, false, NOW);
    three.change(Optional.of(one.getId()), 1, three.getName(), Optional.empty(), false, false, NOW);
    List<Category> ledger = List.of(one, two, three, four);

    // 层级：丙 → 甲 → 乙 → 甲（访问过，停），返回走到的那一层
    assertThat(SERVICE.depthOf(three.getId(), ledger)).isEqualTo(3);

    // 合并的目标检查：沿父链向上找“是不是 丁 的下级”，走到环里访问过的地方就停，判为不是下级，放行
    assertThatCode(() -> SERVICE.checkMergeTarget(four, three, ledger)).doesNotThrowAnyException();

    // 挂父分类的深度检查：甲 的子树里有环（甲的子 乙、乙的子 甲），子树高度走到访问过的地方就停（高度 2），挂到一级 丁 下面 1 + 2 不超过三级，放行
    assertThatCode(() -> SERVICE.checkParent(one, four.getId(), ledger)).doesNotThrowAnyException();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("namesThatAreTaken")
  @DisplayName("重名：同一父分类、同一类型下重名被拦下（已隐藏的也占用），换父分类、换类型、自己可以")
  void checkNameRejectsDuplicatesWithinParentAndType(
      String description, ThrowingCallable check, CategoryErrorCode expectedErrorCode) {
    // CAT-U06（FS-TXN-02 输入字段；FS-SET-02 异常；需求补充说明第 13 条；验收 2、8）
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown -> assertThat(thrown.getErrorCode()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> namesThatAreTaken() {
    // CAT-U06 的账本：餐饮下有 早餐（正常）；交通下有 早班车（已隐藏）；一级有 咖啡
    Category dining = customExpense("餐饮", null);
    Category commute = customExpense("交通", null);
    Category breakfast = customExpense("早餐", dining.getId());
    Category earlyBus = customExpense("早班车", commute.getId());
    earlyBus.hide(NOW);
    Category coffee = customExpense("咖啡", null);
    List<Category> ledger = List.of(dining, commute, breakfast, earlyBus, coffee);
    return Stream.of(
        arguments(
            "在 餐饮 下新建同名的 早餐",
            (ThrowingCallable) () -> SERVICE.checkName(customExpense("早餐", dining.getId()), ledger),
            CategoryErrorCode.CAT_NAME_DUPLICATE),
        arguments(
            "在 交通 下新建同名的 早班车（已有的已隐藏，仍占用名称）",
            (ThrowingCallable)
                () -> SERVICE.checkName(customExpense("早班车", commute.getId()), ledger),
            CategoryErrorCode.CAT_NAME_DUPLICATE),
        arguments(
            "在 餐饮 下新建 早班车（那里没有同名的），通过",
            (ThrowingCallable)
                () -> SERVICE.checkName(customExpense("早班车", dining.getId()), ledger),
            null),
        arguments(
            "新建一级 咖啡（和已有的一级 咖啡 重名）",
            (ThrowingCallable) () -> SERVICE.checkName(customExpense("咖啡", null), ledger),
            CategoryErrorCode.CAT_NAME_DUPLICATE),
        arguments(
            "把 咖啡 改名成 咖啡（还是它自己），通过",
            (ThrowingCallable) () -> SERVICE.checkName(coffee, ledger),
            null),
        arguments(
            "收入分类下新建 餐饮（不同类型之间不比），通过",
            (ThrowingCallable) () -> SERVICE.checkName(customIncome("餐饮"), ledger),
            null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("categoriesWithActiveChildren")
  @DisplayName("隐藏和合并之前：有状态正常的下级被拦下，只有已隐藏的下级或没有下级可以")
  void checkNoActiveChildrenRejectsCategoriesWithActiveChildren(
      String description, ThrowingCallable check, CategoryErrorCode expectedErrorCode) {
    // CAT-U07（FS-TXN-02 处理逻辑第 4、5 步；验收 12、18）
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown -> assertThat(thrown.getErrorCode()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> categoriesWithActiveChildren() {
    // CAT-U07 的账本：一级 甲 下有 乙（正常）、丙（已隐藏）；一级 丁 下只有 戊（已隐藏）；一级 己 没有下级
    Fixture fixture = fixtureWithHiddenAndActiveChildren();
    return Stream.of(
        arguments(
            "甲 有状态正常的下级 乙",
            (ThrowingCallable) () -> SERVICE.checkNoActiveChildren(fixture.jia(), fixture.ledger()),
            CategoryErrorCode.CAT_HAS_CHILDREN),
        arguments(
            "丁 只有已隐藏的下级 戊，通过",
            (ThrowingCallable)
                () -> SERVICE.checkNoActiveChildren(fixture.ding(), fixture.ledger()),
            null),
        arguments(
            "己 没有下级，通过",
            (ThrowingCallable) () -> SERVICE.checkNoActiveChildren(fixture.ji(), fixture.ledger()),
            null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("categoriesWithAnyChildren")
  @DisplayName("删除之前：有任何状态的下级都被拦下，没有下级可以")
  void checkNoChildrenRejectsCategoriesWithAnyChildren(
      String description, ThrowingCallable check, CategoryErrorCode expectedErrorCode) {
    // CAT-U08（验收 22；需求补充说明第 20 条）：下级不分状态
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown -> assertThat(thrown.getErrorCode()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> categoriesWithAnyChildren() {
    // 同 CAT-U07 的账本
    Fixture fixture = fixtureWithHiddenAndActiveChildren();
    return Stream.of(
        arguments(
            "甲 有下级（乙正常、丙已隐藏）",
            (ThrowingCallable) () -> SERVICE.checkNoChildren(fixture.jia(), fixture.ledger()),
            CategoryErrorCode.CAT_HAS_CHILDREN),
        arguments(
            "丁 只有已隐藏的下级 戊（也算下级）",
            (ThrowingCallable) () -> SERVICE.checkNoChildren(fixture.ding(), fixture.ledger()),
            CategoryErrorCode.CAT_HAS_CHILDREN),
        arguments(
            "己 没有下级，通过",
            (ThrowingCallable) () -> SERVICE.checkNoChildren(fixture.ji(), fixture.ledger()),
            null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("categoriesWithHiddenParents")
  @DisplayName("取消隐藏之前：父分类已隐藏被拦下，父分类正常或一级分类可以")
  void checkParentActiveRejectsHiddenParents(
      String description, ThrowingCallable check, CategoryErrorCode expectedErrorCode) {
    // CAT-U09（验收 14）：一级分类不看父分类
    if (expectedErrorCode == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown -> assertThat(thrown.getErrorCode()).isEqualTo(expectedErrorCode));
  }

  static Stream<Arguments> categoriesWithHiddenParents() {
    // CAT-U09 的账本：一级 甲（已隐藏）下有 乙（已隐藏）；一级 丁（正常）下有 戊（已隐藏）；一级 己（已隐藏）
    Category jia = customExpense("甲", null);
    jia.hide(NOW);
    Category yi = customExpense("乙", jia.getId());
    yi.hide(NOW);
    Category ding = customExpense("丁", null);
    Category wu = customExpense("戊", ding.getId());
    wu.hide(NOW);
    Category ji = customExpense("己", null);
    ji.hide(NOW);
    List<Category> ledger = List.of(jia, yi, ding, wu, ji);
    return Stream.of(
        arguments(
            "父分类 甲 已隐藏",
            (ThrowingCallable) () -> SERVICE.checkParentActive(yi, ledger),
            CategoryErrorCode.CAT_PARENT_HIDDEN),
        arguments(
            "父分类 丁 状态正常，通过", (ThrowingCallable) () -> SERVICE.checkParentActive(wu, ledger), null),
        arguments(
            "一级分类 己：不看父分类，通过",
            (ThrowingCallable) () -> SERVICE.checkParentActive(ji, ledger),
            null));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("mergeTargetsThatAreInvalid")
  @DisplayName("合并的目标：不在账本里、已隐藏、类型不一致、是自己、是下级被拦下（消息写明是哪一种），正常的可以")
  void checkMergeTargetRejectsInvalidTargetsWithDistinctMessages(
      String description, ThrowingCallable check, String expectedMessageFragment) {
    // CAT-U10（FS-TXN-02 处理逻辑第 5 步；FS-SET-02 异常；验收 16）：消息分别写明是哪一种
    if (expectedMessageFragment == null) {
      assertThatCode(check::call).doesNotThrowAnyException();
      return;
    }
    assertThatThrownBy(check::call)
        .isInstanceOfSatisfying(
            CategoryException.class,
            thrown -> {
              assertThat(thrown.getErrorCode())
                  .isEqualTo(CategoryErrorCode.CAT_MERGE_TARGET_INVALID);
              assertThat(thrown.getMessage()).contains(expectedMessageFragment);
            });
  }

  static Stream<Arguments> mergeTargetsThatAreInvalid() {
    // CAT-U10 的账本：支出分类 甲（下有 乙）；收入分类 工资收入（正常）、奖金（已隐藏）；支出分类 其他支出（正常）
    Category jia = customExpense("甲", null);
    Category yi = customExpense("乙", jia.getId());
    Category salary = customIncome("工资收入");
    Category bonus = customIncome("奖金");
    bonus.hide(NOW);
    Category otherExpense = customExpense("其他支出", null);
    List<Category> ledger = List.of(jia, yi, salary, bonus, otherExpense);
    return Stream.of(
        arguments(
            "目标是收入分类 工资收入：类型不一致",
            (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, salary, ledger),
            "类型不一致"),
        arguments(
            "目标是已隐藏的 奖金",
            (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, bonus, ledger),
            "已隐藏"),
        arguments(
            "目标是来源自己 甲", (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, jia, ledger), "自己"),
        arguments(
            "目标是来源的下级 乙", (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, yi, ledger), "下级"),
        arguments(
            "目标是别的账本的分类",
            (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, inLedgerQCategory(), ledger),
            "账本"),
        arguments(
            "目标不存在（null）",
            (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, null, ledger),
            "账本"),
        arguments(
            "目标是同类型、状态正常的 其他支出：通过",
            (ThrowingCallable) () -> SERVICE.checkMergeTarget(jia, otherExpense, ledger),
            null));
  }

  @Test
  @DisplayName("层级：一级是 1，往下每一级加一")
  void depthOfCountsLevelsFromOne() {
    // CAT-U11（设计 1.2 节；验收 3）：同 CAT-U05 的三级结构
    Category dining = customExpense("餐饮", null);
    Category breakfast = customExpense("早餐", dining.getId());
    Category soymilk = customExpense("豆浆", breakfast.getId());
    List<Category> ledger = List.of(dining, breakfast, soymilk);

    assertThat(SERVICE.depthOf(dining.getId(), ledger)).isEqualTo(1);
    assertThat(SERVICE.depthOf(breakfast.getId(), ledger)).isEqualTo(2);
    assertThat(SERVICE.depthOf(soymilk.getId(), ledger)).isEqualTo(3);
  }

  @Test
  @DisplayName("新排序：同类型、同父分类里现有最大值加 1，没有时是 1")
  void nextSortOrderIsMaxOfSiblingsPlusOne() {
    // CAT-U12（FS-TXN-02；验收 5、9）：一级支出已有 1 到 29（预置）和 32（自定义）；餐饮下的二级已有 1、2
    List<Category> ledger = new ArrayList<>();
    for (int i = 1; i <= 29; i++) {
      ledger.add(
          Category.copyOfTemplate(
              UUID.randomUUID(),
              LEDGER_P,
              new CategoryTemplateView(
                  UUID.fromString("00000000-0000-0000-0000-000000000001"),
                  CategoryType.EXPENSE,
                  "预置支出" + i,
                  false,
                  false,
                  i),
              NOW));
    }
    Category dining = customExpense("餐饮", null);
    Category commute = customExpense("交通", null);
    ledger.add(dining);
    ledger.add(customExpense("咖啡", null, 32));
    ledger.add(customExpense("早餐", dining.getId(), 1));
    ledger.add(customExpense("夜宵", dining.getId(), 2));
    ledger.add(commute);
    // 一个收入分类：nextSortOrder 按类型筛的另一个分支（类型不一致的不算同辈）也要走到
    ledger.add(customIncome("工资收入"));

    assertThat(SERVICE.nextSortOrder(newExpenseDraft(), ledger)).isEqualTo(33);
    assertThat(SERVICE.nextSortOrder(customExpense("新品", dining.getId()), ledger)).isEqualTo(3);
    assertThat(SERVICE.nextSortOrder(customExpense("新品", commute.getId()), ledger)).isEqualTo(1);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("selectionsToExpand")
  @DisplayName("展开下级：选中的分类和它们的全部下级（含已隐藏）；不在这一账本里的标识照原样留下")
  void withDescendantsExpandsSelectedCategoriesAndTheirChildren(
      String description, Set<UUID> selected, List<Category> ledger, Set<UUID> expected) {
    // CAT-U13（FS-TXN-05 输入字段“分类”；验收 36）
    assertThat(SERVICE.withDescendants(selected, ledger))
        .containsExactlyInAnyOrderElementsOf(expected);
  }

  static Stream<Arguments> selectionsToExpand() {
    // CAT-U13 的账本：餐饮 下有 早餐（正常）、夜宵（已隐藏）；早餐下有 豆浆；交通下有 早班车
    Category dining = customExpense("餐饮", null);
    Category breakfast = customExpense("早餐", dining.getId());
    Category lateNight = customExpense("夜宵", dining.getId());
    lateNight.hide(NOW);
    Category soymilk = customExpense("豆浆", breakfast.getId());
    Category commute = customExpense("交通", null);
    Category earlyBus = customExpense("早班车", commute.getId());
    List<Category> ledger = List.of(dining, breakfast, lateNight, soymilk, commute, earlyBus);
    return Stream.of(
        arguments(
            "选 餐饮",
            Set.of(dining.getId()),
            ledger,
            Set.of(dining.getId(), breakfast.getId(), lateNight.getId(), soymilk.getId())),
        arguments(
            "选 早餐", Set.of(breakfast.getId()), ledger, Set.of(breakfast.getId(), soymilk.getId())),
        arguments("选 豆浆", Set.of(soymilk.getId()), ledger, Set.of(soymilk.getId())),
        arguments(
            "选 餐饮 和 交通",
            Set.of(dining.getId(), commute.getId()),
            ledger,
            Set.of(
                dining.getId(),
                breakfast.getId(),
                lateNight.getId(),
                soymilk.getId(),
                commute.getId(),
                earlyBus.getId())),
        arguments(
            "选别的账本的标识",
            Set.of(OTHER_LEDGER_CATEGORY_ID),
            ledger,
            Set.of(OTHER_LEDGER_CATEGORY_ID)));
  }

  /** CAT-U07、CAT-U08 的造数：一级 甲 下有 乙（正常）、丙（已隐藏）；一级 丁 下只有 戊（已隐藏）；一级 己 没有下级。 */
  private static Fixture fixtureWithHiddenAndActiveChildren() {
    return new Fixture();
  }

  private static final class Fixture {

    private final Category jia;

    private final Category ding;

    private final Category ji;

    private final List<Category> ledger;

    Fixture() {
      Category builtJia = customExpense("甲", null);
      Category yi = customExpense("乙", builtJia.getId());
      Category bing = customExpense("丙", builtJia.getId());
      bing.hide(NOW);
      Category builtDing = customExpense("丁", null);
      Category wu = customExpense("戊", builtDing.getId());
      wu.hide(NOW);
      Category builtJi = customExpense("己", null);
      this.jia = builtJia;
      this.ding = builtDing;
      this.ji = builtJi;
      this.ledger = List.of(builtJia, yi, bing, builtDing, wu, builtJi);
    }

    Category jia() {
      return jia;
    }

    Category ding() {
      return ding;
    }

    Category ji() {
      return ji;
    }

    List<Category> ledger() {
      return ledger;
    }
  }

  /** 新建（还没保存）的支出分类草稿：标识不在账本的分类列表里。 */
  private static Category newExpenseDraft() {
    return customExpense("新品", null);
  }

  /** 别的账本（Q）里的分类的标识。 */
  private static UUID inLedgerQ() {
    return OTHER_LEDGER_CATEGORY_ID;
  }

  /** 别的账本（Q）里的一个分类：账本标识是 Q，不在账本 P 的分类列表里。 */
  private static Category inLedgerQCategory() {
    return Category.create(
        OTHER_LEDGER_CATEGORY_ID,
        LEDGER_Q,
        CategoryType.EXPENSE,
        "兼职",
        Optional.empty(),
        Optional.empty(),
        false,
        false,
        UUID.randomUUID(),
        1,
        NOW);
  }

  /** 造一个自定义的支出分类：状态正常、排序 1，挂在传入的父分类下面（null 是一级）。 */
  private static Category customExpense(String name, UUID parentId) {
    return customExpense(name, parentId, 1);
  }

  /** 同上，排序照传入的值。 */
  private static Category customExpense(String name, UUID parentId, int sortOrder) {
    return Category.create(
        UUID.randomUUID(),
        LEDGER_P,
        CategoryType.EXPENSE,
        name,
        Optional.ofNullable(parentId),
        Optional.empty(),
        false,
        false,
        UUID.randomUUID(),
        sortOrder,
        NOW);
  }

  /** 造一个自定义的收入分类：状态正常、排序 1、一级。 */
  private static Category customIncome(String name) {
    return Category.create(
        UUID.randomUUID(),
        LEDGER_P,
        CategoryType.INCOME,
        name,
        Optional.empty(),
        Optional.empty(),
        false,
        false,
        UUID.randomUUID(),
        1,
        NOW);
  }
}
