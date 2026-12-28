package io.github.cwowhappy.familyfinance.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategorySetupService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 账本应用服务的编排：家庭账本的创建和查找、能访问的账本列表（PER-U06）、账本置为已删除。 仓储、预置分类的应用服务、访问判定和端口（{@link
 * FamilyMembershipQuery}）用 Mockito 的替身； 聚合用真实的实例。“现在”由固定的时钟给出。
 */
class LedgerServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  /** 比 T0 晚的时刻（家庭账本创建得比个人账本晚）。 */
  private static final Instant T1 = T0.plusSeconds(3600);

  private static final UUID ZHANG = UUID.randomUUID();

  /** 没有家庭的人。 */
  private static final UUID WANG = UUID.randomUUID();

  /** zhang 是管理员的家庭 F1（“张家”）。 */
  private static final UUID F1 = UUID.randomUUID();

  private final LedgerRepository ledgers = mock(LedgerRepository.class);

  private final CategorySetupService categorySetup = mock(CategorySetupService.class);

  private final LedgerAccessService access = mock(LedgerAccessService.class);

  private final FamilyMembershipQuery familyMemberships = mock(FamilyMembershipQuery.class);

  private final UuidV7Generator idGenerator = mock(UuidV7Generator.class);

  private LedgerService service;

  @BeforeEach
  void setUp() {
    service = new LedgerService(ledgers, categorySetup, idGenerator, access, familyMemberships);
    when(ledgers.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  @Test
  @DisplayName("能访问的账本：自己的加上家庭的，创建时间早的在前；家庭账本没了只剩自己的；没有家庭的人只有自己的（PER-U06）")
  void listAccessibleLedgersMergesOwnedAndFamilyLedgers() {
    // PER-U06（设计 1.4 节；验收 45）：家庭账本 P 创建得比 Pz 晚，排在自己那本的后面
    Ledger pz = Ledger.createPersonal(UUID.randomUUID(), UUID.randomUUID(), ZHANG, ZHANG, T0);
    Ledger p = Ledger.createFamily(UUID.randomUUID(), UUID.randomUUID(), F1, "张家", ZHANG, T1);
    when(ledgers.findByOwnerUserId(ZHANG)).thenReturn(List.of(pz));
    when(familyMemberships.activeMembershipOf(ZHANG))
        .thenReturn(Optional.of(new ActiveFamilyMembership(F1, FamilyRoleView.ADMIN)));

    // 家庭账本在：[Pz, P]
    when(ledgers.findByFamilyId(F1)).thenReturn(Optional.of(p));
    assertThat(service.listAccessibleLedgers(ZHANG))
        .extracting(LedgerResponse::id)
        .containsExactly(pz.getId(), p.getId());

    // 家庭解散后找不到家庭账本：[Pz]
    when(ledgers.findByFamilyId(F1)).thenReturn(Optional.empty());
    assertThat(service.listAccessibleLedgers(ZHANG))
        .extracting(LedgerResponse::id)
        .containsExactly(pz.getId());

    // 没有家庭的人：[Pw]
    Ledger pw = Ledger.createPersonal(UUID.randomUUID(), UUID.randomUUID(), WANG, WANG, T0);
    when(ledgers.findByOwnerUserId(WANG)).thenReturn(List.of(pw));
    assertThat(service.listAccessibleLedgers(WANG))
        .extracting(LedgerResponse::id)
        .containsExactly(pw.getId());
  }

  @Test
  @DisplayName("createFamilyLedger：复制一次预置分类，账本和启用的币种是两个不同的标识")
  void createFamilyLedgerCopiesPresetCategoriesWithDistinctIds() {
    UUID ledgerId = UUID.randomUUID();
    UUID enabledCurrencyId = UUID.randomUUID();
    when(idGenerator.next()).thenReturn(ledgerId, enabledCurrencyId);

    LedgerResponse response = service.createFamilyLedger(F1, "张家", ZHANG, T0);

    // 标识是 idGenerator.next() 的两个不同的值：账本用第一个
    assertThat(response.id()).isEqualTo(ledgerId);
    assertThat(ledgerId).isNotEqualTo(enabledCurrencyId);
    ArgumentCaptor<Ledger> saved = ArgumentCaptor.forClass(Ledger.class);
    verify(ledgers).save(saved.capture());
    assertThat(saved.getValue().getId()).isEqualTo(ledgerId);
    // 预置分类的复制在同一个事务里（BR-09），只调了一次
    verify(categorySetup, times(1)).copyPresetCategories(ledgerId, T0);
  }

  @Test
  @DisplayName("markDeleted：取不到账本抛 IllegalStateException；取到时状态变成已删除并保存")
  void markDeletedThrowsWhenMissingAndMarksDeletedWhenFound() {
    Ledger ledger = Ledger.createFamily(UUID.randomUUID(), UUID.randomUUID(), F1, "张家", ZHANG, T0);
    when(ledgers.findById(ledger.getId())).thenReturn(Optional.of(ledger));
    Instant t1 = T0.plusSeconds(60);

    // 取不到账本按预料之外的错误处理（和 getLedger 的口径一致）
    assertThatThrownBy(() -> service.markDeleted(UUID.randomUUID(), t1))
        .isInstanceOf(IllegalStateException.class);

    service.markDeleted(ledger.getId(), t1);
    ArgumentCaptor<Ledger> saved = ArgumentCaptor.forClass(Ledger.class);
    verify(ledgers).save(saved.capture());
    assertThat(saved.getValue().getStatus()).isEqualTo(LedgerStatus.DELETED);
    assertThat(saved.getValue().getUpdatedAt()).isEqualTo(t1);
  }
}
