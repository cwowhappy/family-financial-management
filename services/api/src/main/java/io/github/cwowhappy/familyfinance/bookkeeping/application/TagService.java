package io.github.cwowhappy.familyfinance.bookkeeping.application;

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
import java.text.Collator;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 标签的应用服务（FS-SET-02，设计 1.3 节）：列表、新增、改名和删除。
 *
 * <p>每个公开方法第一行都过 {@link LedgerAccessService} 的统一校验（GR-02、GR-03；设计 2.5 节）： 读的用 {@code READ}，写的用
 * {@code MANAGE_CATEGORY}，账本不存在或不是自己的都是 403。事务的边界在公开方法上（代码规范 3.8）。
 *
 * <p>重名是 {@code TAG_NAME_DUPLICATE}，一个账本满了 50 个再新增是 {@code TAG_LIMIT_EXCEEDED}（设计 1.3 节）； 账本内不重名靠
 * {@code ux_tags_ledger_id_name} 兜底：先查一遍，保存时唯一约束被违反也翻成 {@code TAG_NAME_DUPLICATE} （照 {@code
 * AccountService}、{@code CategoryService} 处理重名的写法；设计 1.6 节）。 查重名之前先去掉请求里名称的首尾空白——仓储不替调用方去空白 （{@link
 * TagRepository#findByLedgerIdAndName}），库里存的都是去过的。 标签在 M1 里没有交易引用，删除是物理删除（决策 10）。
 *
 * <p>同时新建同名标签、同时超过 50 个的情形不加锁（设计 1.5 节）：最坏多出一个，接受。
 */
@Service
public class TagService {

  /** 一个账本最多 50 个标签（FS-SET-02；验收 29）。 */
  private static final long TAG_LIMIT = 50;

  private final TagRepository tags;

  private final LedgerAccessService ledgerAccess;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public TagService(
      TagRepository tags,
      LedgerAccessService ledgerAccess,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.tags = tags;
    this.ledgerAccess = ledgerAccess;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 标签的列表（设计 2.2 节的 {@code GET /tags}）：一个账本的全部标签，按名称的拼音序排（决策 17；F3-U01）， 名称相同时按标识兜底。仓储按 Java
   * 字符串的自然序返回， 拼音序在这里用 {@code Collator} 排——一个账本最多 50 个标签，在应用层排没有代价。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param ledgerId 归属的账本，从路径里取
   * @return 标签，按拼音序排好
   */
  @Transactional(readOnly = true)
  public TagListResponse list(UUID userId, UUID ledgerId) {
    ledgerAccess.requireRead(userId, ledgerId);
    // Collator 不是线程安全的，不做成共享的常量，每次调用取一个实例
    Comparator<Tag> byName =
        Comparator.comparing(Tag::getName, Collator.getInstance(Locale.CHINA))
            .thenComparing(Tag::getId);
    return new TagListResponse(
        tags.findByLedgerId(ledgerId).stream().sorted(byName).map(TagResponse::of).toList());
  }

  /**
   * 新增一个标签（FS-SET-02 处理逻辑第 8 步，TAG-I04 到 I07、I12、I13）：先构造聚合（名称的长度和空白在这里拦）， 再查重名（去空白之后比）、查上限（满 50
   * 个拒绝），保存。 名称的规范化（去空白）在聚合的 {@code create} 里做，查重名用的也是去空白之后的名称。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param request 请求
   * @return 201，建好的标签
   */
  @Transactional
  public TagResponse create(UUID userId, UUID ledgerId, CreateTagRequest request) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Instant now = Instant.now(clock);
    Tag tag = Tag.create(idGenerator.next(), ledgerId, request.name(), userId, now);
    checkDuplicateName(ledgerId, tag.getName(), null);
    if (tags.countByLedgerId(ledgerId) >= TAG_LIMIT) {
      throw new TagException(TagErrorCode.TAG_LIMIT_EXCEEDED, "一个账本最多 50 个标签，先删掉不用的标签再新增");
    }
    try {
      return TagResponse.of(tags.save(tag));
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发新建同一个名称，恰好一个成功，另一个走到这里（照 AccountService 的写法）
      throw duplicateName();
    }
  }

  /**
   * 标签改名（FS-SET-02 处理逻辑第 8 步，TAG-I08 到 I10）：按账本和标识读（不在这一账本里是 404），
   * 查重名时排除自己——改成自己现在的名称不算重名（TAG-I10）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param tagId 标签的标识，从路径里取
   * @param request 请求
   * @return 改名后的标签
   */
  @Transactional
  public TagResponse rename(UUID userId, UUID ledgerId, UUID tagId, UpdateTagRequest request) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Instant now = Instant.now(clock);
    Tag tag = tags.findByLedgerIdAndId(ledgerId, tagId).orElseThrow(() -> notFound(tagId));
    String name = request.name().trim();
    checkDuplicateName(ledgerId, name, tagId);
    tag.rename(name, now);
    try {
      return TagResponse.of(tags.save(tag));
    } catch (DataIntegrityViolationException e) {
      // 唯一约束兜底：并发把名称改成另一个标签的名称，翻成 TAG_NAME_DUPLICATE（照 create 的写法）
      throw duplicateName();
    }
  }

  /**
   * 删除标签（FS-SET-02 处理逻辑第 8 步，TAG-I11、I13、I14）：按账本和标识读（不在这一账本里是 404）， 物理删除——标签没有已删除的状态（决策 10），M1
   * 里没有交易引用它，流水不受影响（TAG-I11）。
   *
   * @param userId 当前的用户
   * @param ledgerId 归属的账本，从路径里取
   * @param tagId 标签的标识，从路径里取
   */
  @Transactional
  public void delete(UUID userId, UUID ledgerId, UUID tagId) {
    ledgerAccess.requireManageCategory(userId, ledgerId);
    Tag tag = tags.findByLedgerIdAndId(ledgerId, tagId).orElseThrow(() -> notFound(tagId));
    tags.delete(tag);
  }

  /**
   * 账本内不重名的核对（设计 1.3 节）：{@code name} 要是去掉首尾空白之后的名称（调用方先去，聚合里的名称也是去过的）； {@code selfId}
   * 是改名时自己的标识（排除自己，TAG-I10），新增时传 {@code null}。
   */
  private void checkDuplicateName(UUID ledgerId, String name, UUID selfId) {
    Optional<Tag> found = tags.findByLedgerIdAndName(ledgerId, name);
    if (found.isPresent() && !found.get().getId().equals(selfId)) {
      throw duplicateName();
    }
  }

  /** 名称重复的异常（设计 1.6 节：先查重、唯一索引兜底，两处同一个码）。 */
  private static TagException duplicateName() {
    return new TagException(TagErrorCode.TAG_NAME_DUPLICATE, "账本里已经有同名的标签，换一个名称");
  }

  /** 标签不在路径里的账本：404，响应里没有任何数据（设计 2.5 节；照 AccountService.notFound 的写法）。 */
  private static DomainException notFound(UUID tagId) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, "标签不存在：" + tagId);
  }
}
