package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateTagRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateTagRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TagRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TagErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TagException;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * 标签应用服务的用例编排（计划 Task 7）：每个公开方法第一行是权限判定、 查重名和上限的次序（设计 1.3 节）、四个错误（重名、上限、改名时排除自己、不存在）、
 * 请求里的名称先去掉首尾空白再查重名（Task 5 评审的发现：仓储不替调用方去空白）、 唯一约束的违例翻成 {@code TAG_NAME_DUPLICATE}（设计 1.6 节，照
 * CategoryService 的写法）。
 *
 * <p>仓储和 {@link LedgerAccessService} 用 Mockito 替身；聚合 {@link Tag} 用真实的实例（规则本身在领域层，
 * 这里只核对编排）。“现在”由固定的时钟给出。
 */
class TagServiceTest {

  /** 用例里的“现在”：固定的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-28T02:00:00Z");

  /** 一个账本最多 50 个标签（FS-SET-02；验收 29）。 */
  private static final long TAG_LIMIT = 50;

  private static final UUID USER = UUID.randomUUID();

  private static final UUID LEDGER = UUID.randomUUID();

  private final TagRepository tags = mock(TagRepository.class);

  private final LedgerAccessService ledgerAccess = mock(LedgerAccessService.class);

  private TagService service;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    service = new TagService(tags, ledgerAccess, new UuidV7Generator(clock), clock);
    when(tags.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
  }

  // ---------------------------------------------------------------- list

  @Test
  @DisplayName("list 判读权限，列表在应用层按名称的拼音序排（决策 17；设计 2.2 节的 GET /tags）")
  void listChecksReadPermissionAndSortsItemsByPinyin() {
    Tag banana = Tag.create(UUID.randomUUID(), LEDGER, "香蕉", USER, T0);
    Tag apple = Tag.create(UUID.randomUUID(), LEDGER, "苹果", USER, T0);
    Tag spinach = Tag.create(UUID.randomUUID(), LEDGER, "菠菜", USER, T0);
    // 仓储按 Java 字符串的自然序返回（码点序 苹果、菠菜、香蕉），拼音序由应用层排出来（F3-U01 的编排）
    when(tags.findByLedgerId(LEDGER)).thenReturn(List.of(banana, apple, spinach));

    TagListResponse response = service.list(USER, LEDGER);

    verify(ledgerAccess).requireRead(USER, LEDGER);
    assertThat(response.items()).extracting(TagResponse::name).containsExactly("菠菜", "苹果", "香蕉");
    assertThat(response.items().getFirst().id()).isEqualTo(spinach.getId());
  }

  // ---------------------------------------------------------------- create

  @Test
  @DisplayName("create 次序：权限判定 → 构造聚合 → 查重名 → 查上限 → 保存（设计 1.3 节的编排）")
  void createOrderIsPermissionCreateCheckDuplicateCheckLimitSave() {
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.empty());
    when(tags.countByLedgerId(LEDGER)).thenReturn(0L);

    service.create(USER, LEDGER, new CreateTagRequest("可报销"));

    InOrder order = inOrder(ledgerAccess, tags);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(tags).findByLedgerIdAndName(LEDGER, "可报销");
    order.verify(tags).countByLedgerId(LEDGER);
    order.verify(tags).save(any(Tag.class));
  }

  @Test
  @DisplayName("create 请求里的名称带首尾空白：先去掉空白再查重名，建出来的标签存的是去过的名称（TAG-I05、I07 的编排）")
  void createTrimsNameBeforeDuplicateCheckAndStoresTrimmedName() {
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.empty());
    when(tags.countByLedgerId(LEDGER)).thenReturn(0L);

    TagResponse response = service.create(USER, LEDGER, new CreateTagRequest("  可报销 "));

    verify(tags).findByLedgerIdAndName(LEDGER, "可报销");
    ArgumentCaptor<Tag> saved = ArgumentCaptor.forClass(Tag.class);
    verify(tags).save(saved.capture());
    assertThat(saved.getValue().getName()).isEqualTo("可报销");
    assertThat(saved.getValue().getLedgerId()).isEqualTo(LEDGER);
    assertThat(saved.getValue().getCreatedBy()).contains(USER);
    assertThat(saved.getValue().getCreatedAt()).isEqualTo(T0);
    assertThat(response.name()).isEqualTo("可报销");
    assertThat(response.createdAt()).isEqualTo(T0);
    assertThat(response.updatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("create 重名（去空白之后命中）：TAG_NAME_DUPLICATE，不保存（TAG-I05 的编排）")
  void createWithDuplicateNameIsRejected() {
    Tag existing = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> service.create(USER, LEDGER, new CreateTagRequest("可报销")))
        .isInstanceOfSatisfying(
            TagException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(TagErrorCode.TAG_NAME_DUPLICATE));
    verify(tags, never()).countByLedgerId(any());
    verify(tags, never()).save(any());
  }

  @Test
  @DisplayName("create 重名在查上限之前拦下：不用再数标签数（设计 1.3 节的编排次序）")
  void createDuplicateCheckComesBeforeLimitCheck() {
    Tag existing = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> service.create(USER, LEDGER, new CreateTagRequest("可报销")))
        .isInstanceOf(TagException.class);
    verify(tags, never()).countByLedgerId(any());
  }

  @Test
  @DisplayName("create 账本已满 50 个：TAG_LIMIT_EXCEEDED，不保存（TAG-I12 的编排）")
  void createAtLimitIsRejected() {
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.empty());
    when(tags.countByLedgerId(LEDGER)).thenReturn(TAG_LIMIT);

    assertThatThrownBy(() -> service.create(USER, LEDGER, new CreateTagRequest("可报销")))
        .isInstanceOfSatisfying(
            TagException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(TagErrorCode.TAG_LIMIT_EXCEEDED));
    verify(tags, never()).save(any());
  }

  @Test
  @DisplayName("create 保存时唯一约束被违反（并发的重名）：翻成 TAG_NAME_DUPLICATE 的领域异常（设计 1.6 节）")
  void duplicateNameFromUniqueConstraintBecomesTagException() {
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.empty());
    when(tags.countByLedgerId(LEDGER)).thenReturn(0L);
    when(tags.save(any())).thenThrow(new DataIntegrityViolationException("ux_tags_ledger_id_name"));

    assertThatThrownBy(() -> service.create(USER, LEDGER, new CreateTagRequest("可报销")))
        .isInstanceOf(TagException.class)
        .extracting(e -> ((TagException) e).getErrorCode())
        .isEqualTo(TagErrorCode.TAG_NAME_DUPLICATE);
  }

  // ---------------------------------------------------------------- rename

  @Test
  @DisplayName("rename 次序：权限判定 → 按账本和标识读 → 查重名（排除自己）→ 改名 → 保存（设计 1.3 节的编排）")
  void renameOrderIsPermissionLoadDuplicateCheckRenameSave() {
    Tag tag = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndId(LEDGER, tag.getId())).thenReturn(Optional.of(tag));
    when(tags.findByLedgerIdAndName(LEDGER, "报销中")).thenReturn(Optional.empty());

    TagResponse response = service.rename(USER, LEDGER, tag.getId(), new UpdateTagRequest("报销中"));

    InOrder order = inOrder(ledgerAccess, tags);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(tags).findByLedgerIdAndId(LEDGER, tag.getId());
    order.verify(tags).findByLedgerIdAndName(LEDGER, "报销中");
    order.verify(tags).save(tag);
    assertThat(response.name()).isEqualTo("报销中");
    assertThat(response.updatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("rename 请求里的名称带首尾空白：先去掉空白再查重名（Task 5 评审的发现）")
  void renameTrimsNameBeforeDuplicateCheck() {
    Tag tag = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndId(LEDGER, tag.getId())).thenReturn(Optional.of(tag));
    when(tags.findByLedgerIdAndName(LEDGER, "报销中")).thenReturn(Optional.empty());

    service.rename(USER, LEDGER, tag.getId(), new UpdateTagRequest("  报销中 "));

    verify(tags).findByLedgerIdAndName(LEDGER, "报销中");
    ArgumentCaptor<Tag> saved = ArgumentCaptor.forClass(Tag.class);
    verify(tags).save(saved.capture());
    assertThat(saved.getValue().getName()).isEqualTo("报销中");
  }

  @Test
  @DisplayName("rename 改成别的标签的名称：TAG_NAME_DUPLICATE，原标签不变（TAG-I09 的编排）")
  void renameIntoDuplicateNameIsRejected() {
    Tag tag = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    Tag other = Tag.create(UUID.randomUUID(), LEDGER, "出差", USER, T0);
    when(tags.findByLedgerIdAndId(LEDGER, tag.getId())).thenReturn(Optional.of(tag));
    when(tags.findByLedgerIdAndName(LEDGER, "出差")).thenReturn(Optional.of(other));

    assertThatThrownBy(() -> service.rename(USER, LEDGER, tag.getId(), new UpdateTagRequest("出差")))
        .isInstanceOfSatisfying(
            TagException.class,
            e -> assertThat(e.getErrorCode()).isEqualTo(TagErrorCode.TAG_NAME_DUPLICATE));
    verify(tags, never()).save(any());
    assertThat(tag.getName()).isEqualTo("可报销");
    assertThat(tag.getUpdatedAt()).isEqualTo(T0);
  }

  @Test
  @DisplayName("rename 改成自己现在的名称（去空白之后相同）：不算重名（TAG-I10 的编排）")
  void renameToOwnNameIsAllowed() {
    Tag tag = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndId(LEDGER, tag.getId())).thenReturn(Optional.of(tag));
    when(tags.findByLedgerIdAndName(LEDGER, "可报销")).thenReturn(Optional.of(tag));

    TagResponse response = service.rename(USER, LEDGER, tag.getId(), new UpdateTagRequest("可报销"));

    verify(tags).save(tag);
    assertThat(response.name()).isEqualTo("可报销");
    assertThat(response.id()).isEqualTo(tag.getId());
  }

  @Test
  @DisplayName("rename 保存时唯一约束被违反（并发的改名）：也翻成 TAG_NAME_DUPLICATE（设计 1.6 节）")
  void renameDuplicateFromUniqueConstraintBecomesTagException() {
    Tag tag = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndId(LEDGER, tag.getId())).thenReturn(Optional.of(tag));
    when(tags.findByLedgerIdAndName(LEDGER, "报销中")).thenReturn(Optional.empty());
    when(tags.save(any())).thenThrow(new DataIntegrityViolationException("ux_tags_ledger_id_name"));

    assertThatThrownBy(() -> service.rename(USER, LEDGER, tag.getId(), new UpdateTagRequest("报销中")))
        .isInstanceOf(TagException.class)
        .extracting(e -> ((TagException) e).getErrorCode())
        .isEqualTo(TagErrorCode.TAG_NAME_DUPLICATE);
  }

  // ---------------------------------------------------------------- delete

  @Test
  @DisplayName("delete 次序：权限判定 → 按账本和标识读 → 物理删除（设计 1.3 节的编排）")
  void deleteOrderIsPermissionLoadDelete() {
    Tag tag = Tag.create(UUID.randomUUID(), LEDGER, "可报销", USER, T0);
    when(tags.findByLedgerIdAndId(LEDGER, tag.getId())).thenReturn(Optional.of(tag));

    service.delete(USER, LEDGER, tag.getId());

    InOrder order = inOrder(ledgerAccess, tags);
    order.verify(ledgerAccess).requireManageCategory(USER, LEDGER);
    order.verify(tags).findByLedgerIdAndId(LEDGER, tag.getId());
    order.verify(tags).delete(tag);
  }

  @Test
  @DisplayName("rename 的标签不在这一账本里（别的账本的、不存在的）：404（TAG-I13、I14 的编排）")
  void renameMissingTagIsNotFound() {
    when(tags.findByLedgerIdAndId(eq(LEDGER), any())).thenReturn(Optional.empty());

    assertThatThrownBy(
            () -> service.rename(USER, LEDGER, UUID.randomUUID(), new UpdateTagRequest("可报销")))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    verify(tags, never()).save(any());
  }

  @Test
  @DisplayName("delete 的标签不在这一账本里（别的账本的、不存在的）：404，什么都不删（TAG-I13、I14 的编排）")
  void deleteMissingTagIsNotFound() {
    when(tags.findByLedgerIdAndId(eq(LEDGER), any())).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.delete(USER, LEDGER, UUID.randomUUID()))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(GlobalErrorCode.NOT_FOUND);
    verify(tags, never()).delete(any());
  }
}
