package io.github.cwowhappy.familyfinance.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** 账本聚合。用例是 LGR-U01、LGR-U02（FS-ACC-02 第 1 步；设计 1.3 节），见 test-cases/个人账本.md。 */
class LedgerTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  @Test
  @DisplayName("个人账本的默认值：名称、图标、本位币、启用的币种、状态和归属")
  void createPersonalHasDefaults() {
    // LGR-U01（FS-ACC-02 处理逻辑第 1 步，ACC-R03）
    UUID id = UUID.randomUUID();
    UUID enabledCurrencyId = UUID.randomUUID();
    UUID ownerId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();

    Ledger ledger = Ledger.createPersonal(id, enabledCurrencyId, ownerId, createdBy, T0);

    assertThat(ledger.getId()).isEqualTo(id);
    assertThat(ledger.getType()).isEqualTo(LedgerType.PERSONAL);
    assertThat(ledger.getName()).isEqualTo("我的账本");
    assertThat(ledger.getIcon()).isEqualTo("default");
    assertThat(ledger.getBaseCurrency()).isEqualTo("CNY");
    assertThat(ledger.getEnabledCurrencies()).containsExactly("CNY");
    assertThat(ledger.getStatus()).isEqualTo(LedgerStatus.ACTIVE);
    assertThat(ledger.getOwnerUserId()).contains(ownerId);
    assertThat(ledger.getFamilyId()).isEmpty();
    assertThat(ledger.getCreatedBy()).contains(createdBy);
    assertThat(ledger.getCreatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("创建时间和修改时间都写成传入的 now，不由回调取时间")
  void timestampsComeFromTheGivenNow() {
    // 全局约束的“时间”一条：工厂方法把两个时间戳都定下来，@PrePersist、@PostLoad 只补“已保存”的标记
    Ledger ledger =
        Ledger.createPersonal(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), T0);

    assertThat(ledger.getCreatedAt()).isEqualTo(T0);
    assertThat(ledger.getUpdatedAt()).isEqualTo(T0);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ownershipThatViolatesTheInvariant")
  @DisplayName("个人账本必须有归属用户且不归属家庭，家庭账本必须有归属家庭且不归属用户")
  void ownerOrFamilyIsRequiredByType(
      String description, LedgerType type, UUID ownerUserId, UUID familyId) {
    // LGR-U02（设计 1.3 节）：不构造出对象，数据库的 CHECK 兜底
    assertThatThrownBy(() -> createLedger(type, ownerUserId, familyId))
        .isInstanceOf(IllegalArgumentException.class);
  }

  static Stream<Arguments> ownershipThatViolatesTheInvariant() {
    return Stream.of(
        arguments("个人账本没有归属用户", LedgerType.PERSONAL, null, null),
        arguments("个人账本没有归属用户但归属了家庭", LedgerType.PERSONAL, null, UUID.randomUUID()),
        arguments("个人账本既归属用户又归属家庭", LedgerType.PERSONAL, UUID.randomUUID(), UUID.randomUUID()),
        arguments("家庭账本没有归属家庭", LedgerType.FAMILY, null, null),
        arguments("家庭账本归属了用户", LedgerType.FAMILY, UUID.randomUUID(), null),
        arguments("家庭账本既归属家庭又归属用户", LedgerType.FAMILY, UUID.randomUUID(), UUID.randomUUID()));
  }

  @Test
  @DisplayName("家庭账本归属家庭、不归属用户：其余的默认值和个人账本一致")
  void familyLedgerBelongsToFamilyOnly() {
    // LGR-U02 的正面情形：家庭账本的构造随 F-004 使用，不变量不把合法的家庭账本也拦下
    UUID id = UUID.randomUUID();
    UUID familyId = UUID.randomUUID();

    Ledger ledger =
        Ledger.create(
            id,
            LedgerType.FAMILY,
            "测试账本",
            "default",
            "CNY",
            Set.of(new EnabledCurrency(UUID.randomUUID(), "CNY")),
            null,
            familyId,
            UUID.randomUUID(),
            T0);

    assertThat(ledger.getId()).isEqualTo(id);
    assertThat(ledger.getType()).isEqualTo(LedgerType.FAMILY);
    assertThat(ledger.getOwnerUserId()).isEmpty();
    assertThat(ledger.getFamilyId()).contains(familyId);
    assertThat(ledger.getEnabledCurrencies()).containsExactly("CNY");
    assertThat(ledger.getStatus()).isEqualTo(LedgerStatus.ACTIVE);
  }

  @Test
  @DisplayName("家庭账本的默认值：类型、归属家庭、归属用户为空、名称、图标、币种、状态、创建人（FAM-U24）")
  void createFamilyHasDefaults() {
    // FAM-U24（BR-02）：名称取家庭的名称，其余默认值和个人账本一致
    UUID id = UUID.randomUUID();
    UUID enabledCurrencyId = UUID.randomUUID();
    UUID familyId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();

    Ledger ledger = Ledger.createFamily(id, enabledCurrencyId, familyId, "张家", createdBy, T0);

    assertThat(ledger.getId()).isEqualTo(id);
    assertThat(ledger.getType()).isEqualTo(LedgerType.FAMILY);
    assertThat(ledger.getFamilyId()).contains(familyId);
    assertThat(ledger.getOwnerUserId()).isEmpty();
    assertThat(ledger.getName()).isEqualTo("张家");
    assertThat(ledger.getIcon()).isEqualTo("default");
    assertThat(ledger.getBaseCurrency()).isEqualTo("CNY");
    assertThat(ledger.getEnabledCurrencies()).containsExactly("CNY");
    assertThat(ledger.getStatus()).isEqualTo(LedgerStatus.ACTIVE);
    assertThat(ledger.getCreatedBy()).contains(createdBy);
    assertThat(ledger.getCreatedAt()).isEqualTo(T0);
    assertThat(ledger.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("delete：状态正常时变成已删除、修改时间是传入的时刻；再删一次不做任何事（FAM-U25）")
  void deleteMarksDeletedOnce() {
    // FAM-U25（验收 55）：删除是幂等的，重复的删除不改第一次的修改时间
    Ledger ledger =
        Ledger.createFamily(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "张家", UUID.randomUUID(), T0);
    Instant t1 = T0.plusSeconds(60);
    Instant t2 = T0.plusSeconds(120);

    ledger.delete(t1);
    ledger.delete(t2);

    assertThat(ledger.getStatus()).isEqualTo(LedgerStatus.DELETED);
    assertThat(ledger.getUpdatedAt()).isEqualTo(t1);
  }

  @Test
  @DisplayName("个人账本的创建人必填")
  void createPersonalRequiresCreatedBy() {
    // 创建人是注册的用户自己（设计 3.2 节的 created_by），CHECK 约束不兜这一列，工厂要拦住；
    // 和同一工厂里其它必填参数一样走 Objects.requireNonNull
    assertThatThrownBy(() ->
            Ledger.createPersonal(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, T0))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("创建人不能为空");
  }

  @Test
  @DisplayName("本位币必须在启用的币种里")
  void baseCurrencyMustBeEnabled() {
    // LGR-U02（设计 1.3 节）
    UUID id = UUID.randomUUID();
    Set<EnabledCurrency> enabledCurrencies = Set.of(new EnabledCurrency(UUID.randomUUID(), "CNY"));

    assertThatThrownBy(() ->
            Ledger.create(
                id,
                LedgerType.PERSONAL,
                "我的账本",
                "default",
                "USD",
                enabledCurrencies,
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                T0))
        .isInstanceOf(IllegalArgumentException.class);
  }

  /** 用指定的归属构造一本账本，其余的值取默认（家庭账本的名称、图标随 F-004 定）。 */
  private static Ledger createLedger(LedgerType type, UUID ownerUserId, UUID familyId) {
    return Ledger.create(
        UUID.randomUUID(),
        type,
        "测试账本",
        "default",
        "CNY",
        Set.of(new EnabledCurrency(UUID.randomUUID(), "CNY")),
        ownerUserId,
        familyId,
        UUID.randomUUID(),
        T0);
  }
}
