package io.github.cwowhappy.familyfinance.family.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 成员档案（聚合根）。用例是 FAM-U18 到 FAM-U23，见 test-cases/家庭.md。
 *
 * <p>写方法的时间、“今天”都由调用方传入，聚合里不存时钟（全局约束的“时间”一条）。
 */
class MemberProfileTest {

  /** 用例里的 T0：创建的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-28T08:00:00Z");

  private static final Instant T1 = Instant.parse("2026-12-28T09:00:00Z");

  private static final Instant T2 = Instant.parse("2026-12-28T10:00:00Z");

  private static final Instant T3 = Instant.parse("2026-12-28T11:00:00Z");

  /** “今天”（FS-ACC-06 输入字段）：档案判“出生日期不晚于今天”用它，由应用服务从 BusinessDates 取了传进来。 */
  private static final LocalDate TODAY = LocalDate.parse("2026-12-28");

  @Test
  @DisplayName("新增档案：姓名、关系、出生日期照传入的值，状态正常、没有绑定（FAM-U18）")
  void createUsesGivenValuesAndStartsUnbound() {
    // FAM-U18（FS-ACC-06 输入字段；验收 28）
    UUID id = UUID.randomUUID();
    UUID familyId = UUID.randomUUID();
    UUID createdBy = UUID.randomUUID();

    MemberProfile profile =
        MemberProfile.create(
            id,
            familyId,
            " 小张 ",
            Relationship.CHILD,
            LocalDate.parse("2018-05-06"),
            createdBy,
            TODAY,
            T0);

    assertThat(profile.getId()).isEqualTo(id);
    assertThat(profile.getFamilyId()).isEqualTo(familyId);
    assertThat(profile.getName()).isEqualTo("小张");
    assertThat(profile.getRelationship()).isEqualTo(Relationship.CHILD);
    assertThat(profile.getBirthDate()).contains(LocalDate.parse("2018-05-06"));
    assertThat(profile.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
    assertThat(profile.getMembershipId()).isEmpty();
    assertThat(profile.getCreatedBy()).isEqualTo(createdBy);
    assertThat(profile.getCreatedAt()).isEqualTo(T0);
    assertThat(profile.getUpdatedAt()).isEqualTo(T0);
    assertThat(profile.isNew()).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("creationsThatViolateTheRules")
  @DisplayName("新增时姓名空、只有空白、超长、出生日期晚于今天都被拦下，明细照用例（FAM-U19）")
  void createRejectsInvalidInputsWithDetails(
      String description, ThrowingCallable creation, String field, String code) {
    // FAM-U19（FS-ACC-06 输入字段；验收 28）
    assertThatThrownBy(creation::call)
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails())
                  .extracting(ErrorDetail::field, ErrorDetail::code)
                  .containsExactly(Tuple.tuple(field, code));
            });
  }

  static Stream<Arguments> creationsThatViolateTheRules() {
    return Stream.of(
        arguments("姓名空", (ThrowingCallable) () -> create("", null), "name", "NOT_BLANK"),
        arguments("姓名只有空白", (ThrowingCallable) () -> create("   ", null), "name", "NOT_BLANK"),
        arguments(
            "姓名 21 个字", (ThrowingCallable) () -> create("张".repeat(21), null), "name", "SIZE"),
        arguments(
            "出生日期晚于今天",
            (ThrowingCallable) () -> create("小张", LocalDate.parse("2026-12-29")),
            "birthDate",
            "AFTER_TODAY"));
  }

  @Test
  @DisplayName("出生日期正好是今天：过了边界，构造出对象（FAM-U19 的边界）")
  void createAcceptsBirthDateOfToday() {
    MemberProfile profile = create("小张", TODAY);

    assertThat(profile.getBirthDate()).contains(TODAY);
  }

  @Test
  @DisplayName("修改档案：姓名、关系、出生日期（清空）变了；出生日期晚于今天被拦下且对象不变（FAM-U20）")
  void changeUpdatesFieldsAndRejectsFutureBirthDate() {
    // FAM-U20（验收 28）
    UUID createdBy = UUID.randomUUID();
    MemberProfile profile =
        MemberProfile.create(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "小张",
            Relationship.CHILD,
            LocalDate.parse("2018-05-06"),
            createdBy,
            TODAY,
            T0);

    profile.change("小张甲", Relationship.SIBLING, null, TODAY, T1);

    assertThat(profile.getName()).isEqualTo("小张甲");
    assertThat(profile.getRelationship()).isEqualTo(Relationship.SIBLING);
    assertThat(profile.getBirthDate()).isEmpty();
    assertThat(profile.getCreatedBy()).isEqualTo(createdBy);
    assertThat(profile.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
    assertThat(profile.getCreatedAt()).isEqualTo(T0);
    assertThat(profile.getUpdatedAt()).isEqualTo(T1);

    // 出生日期晚于今天：抛异常，对象不变（失败这次传一个更晚的时刻，修改时间若被先改后校验就拦得住）
    assertThatThrownBy(() ->
            profile.change(
                "小张乙",
                Relationship.OTHER,
                LocalDate.parse("2026-12-29"),
                TODAY,
                T1.plusSeconds(60)))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getDetails())
                  .extracting(ErrorDetail::field, ErrorDetail::code)
                  .containsExactly(Tuple.tuple("birthDate", "AFTER_TODAY"));
            });
    assertThat(profile.getName()).isEqualTo("小张甲");
    assertThat(profile.getRelationship()).isEqualTo(Relationship.SIBLING);
    assertThat(profile.getUpdatedAt()).isEqualTo(T1);
  }

  @Test
  @DisplayName("绑定：没绑定的能绑一次；已绑定、已归档的再绑都抛 ACC_PROFILE_NOT_BINDABLE（FAM-U21）")
  void bindOnlyWorksForUnboundActiveProfile() {
    // FAM-U21（BR-03；验收 19）
    UUID membershipOfZhang = UUID.randomUUID();
    MemberProfile first = create("档案甲", null);
    first.bind(membershipOfZhang, T1);
    assertThat(first.getMembershipId()).contains(membershipOfZhang);
    assertThat(first.getUpdatedAt()).isEqualTo(T1);

    UUID membershipOfLi = UUID.randomUUID();
    // 已经绑定：再绑抛
    assertThatThrownBy(() -> first.bind(membershipOfLi, T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_PROFILE_NOT_BINDABLE));
    // 绑定了别的成员的档案：再绑抛
    MemberProfile second = create("档案乙", null);
    second.bind(UUID.randomUUID(), T1);
    assertThatThrownBy(() -> second.bind(membershipOfLi, T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_PROFILE_NOT_BINDABLE));
    // 已归档：不能绑
    MemberProfile third = create("档案丙", null);
    third.archive(T1);
    assertThatThrownBy(() -> third.bind(membershipOfLi, T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_PROFILE_NOT_BINDABLE));
    assertThat(third.getMembershipId()).isEmpty();
  }

  @Test
  @DisplayName("解绑：绑定的清掉，没有绑定的不做任何事、不抛（FAM-U22）")
  void unbindClearsBindingAndIgnoresUnboundOne() {
    // FAM-U22（BR-05；验收 33）
    MemberProfile bound = create("档案甲", null);
    bound.bind(UUID.randomUUID(), T0);
    bound.unbind(T1);
    assertThat(bound.getMembershipId()).isEmpty();
    assertThat(bound.getUpdatedAt()).isEqualTo(T1);

    MemberProfile unbound = create("档案乙", null);
    unbound.unbind(T1);
    assertThat(unbound.getMembershipId()).isEmpty();
    assertThat(unbound.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("归档和取消归档：没绑定的能归档、已归档时不变；绑定中的归档抛 ACC_PROFILE_IN_USE（FAM-U23）")
  void archiveRequiresUnboundAndIsIdempotent() {
    // FAM-U23（FS-ACC-06 处理逻辑第 2 步；验收 30、31）
    MemberProfile first = create("档案甲", null);
    first.archive(T1);
    assertThat(first.getStatus()).isEqualTo(ProfileStatus.ARCHIVED);
    assertThat(first.getUpdatedAt()).isEqualTo(T1);
    // 已经归档：不变（修改时间还是 T1）
    first.archive(T2);
    assertThat(first.getStatus()).isEqualTo(ProfileStatus.ARCHIVED);
    assertThat(first.getUpdatedAt()).isEqualTo(T1);
    // 取消归档
    first.unarchive(T3);
    assertThat(first.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
    assertThat(first.getUpdatedAt()).isEqualTo(T3);
    // 已经是正常状态：取消归档不做任何事（修改时间还是 T3）
    first.unarchive(T3.plusSeconds(60));
    assertThat(first.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
    assertThat(first.getUpdatedAt()).isEqualTo(T3);

    // 绑定中的档案：归档抛
    MemberProfile second = create("档案乙", null);
    second.bind(UUID.randomUUID(), T0);
    assertThatThrownBy(() -> second.archive(T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_PROFILE_IN_USE));
    assertThat(second.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
  }

  /** 用传入的姓名和出生日期构造一个档案，其余取固定值。 */
  private static MemberProfile create(String name, LocalDate birthDate) {
    return MemberProfile.create(
        UUID.randomUUID(),
        UUID.randomUUID(),
        name,
        Relationship.CHILD,
        birthDate,
        UUID.randomUUID(),
        TODAY,
        T0);
  }
}
