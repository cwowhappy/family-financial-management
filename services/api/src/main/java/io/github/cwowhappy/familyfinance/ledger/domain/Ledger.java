package io.github.cwowhappy.familyfinance.ledger.domain;

import io.github.cwowhappy.familyfinance.ledger.domain.exception.LedgerSettingsException;
import io.github.cwowhappy.familyfinance.ledger.domain.exception.SetErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 账本：数据的归属单位（设计 1.3 节）。聚合里带着启用的币种（{@link EnabledCurrency}，账本的从表）。
 *
 * <p>不变量（LGR-U02）：个人账本必须有归属用户、归属家庭为空，家庭账本相反（数据库的 CHECK 约束兜底，设计 3.2 节）； 本位币必须在启用的币种里。
 * 一个用户最多一个正常的个人账本、一个家庭最多一个正常的家庭账本（BR-02），由带条件的唯一索引保证。
 *
 * <p>修改的入口：{@code changeSettings} 改启用的币种（F-005 的设计 1.3 节；聚合只收结果值， 字典的核对、排它锁、编排和审计在账本设置的应用服务里）。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以和 {@code User} 一样带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。
 */
@Entity
@Table(name = "ledgers")
public class Ledger {

  /** 个人账本的默认名称（FS-ACC-02 第 1 步，ACC-R03）。 */
  public static final String DEFAULT_NAME = "我的账本";

  /** 默认图标：预置图标集里的键，这次只有这一个（设计 3.2 节）。 */
  public static final String DEFAULT_ICON = "default";

  /** 默认的本位币和启用的币种：人民币（FS-ACC-02 第 1 步）。 */
  public static final String DEFAULT_BASE_CURRENCY = "CNY";

  /** 名称的上限，和迁移的列宽一致（列 {@code varchar(20)}，V0006）。 */
  private static final int NAME_MAX_CODE_POINTS = 20;

  @Id private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private LedgerType type;

  @Column(name = "name", length = 20, nullable = false)
  private String name;

  @Column(name = "icon", length = 64, nullable = false)
  private String icon;

  /** 本位币，外键到 currencies.code（设计 3.2 节）。 */
  @Column(name = "base_currency", length = 3, nullable = false)
  private String baseCurrency;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private LedgerStatus status;

  /** 归属的家庭，个人账本为空；外键 {@code fk_ledgers_family_id} 建于 V0013（设计 3.2 节）。 */
  @Column(name = "family_id")
  private UUID familyId;

  /** 归属的用户，家庭账本为空（设计 3.2 节）。 */
  @Column(name = "owner_user_id")
  private UUID ownerUserId;

  /** 创建人：个人账本是注册的用户自己，系统生成的示例账本为空（设计 3.2 节）。 */
  @Column(name = "created_by")
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 账本启用的币种（账本的从表，设计 3.2 节的 ledger_currencies），随聚合一起保存。 */
  @OneToMany(mappedBy = "ledger", cascade = CascadeType.ALL, orphanRemoval = true)
  private Set<EnabledCurrency> enabledCurrencies = new LinkedHashSet<>();

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Ledger() {}

  /**
   * 注册成功时的个人账本（FS-ACC-02 第 1 步，ACC-R03）：名称“我的账本”，图标 {@code default}， 本位币和启用的币种都是人民币，状态正常。
   *
   * <p>创建人必填：个人账本是注册的用户自己建的（设计 3.2 节），CHECK 约束不兜这一列。 系统生成的示例账本（M5）可以为空，到时候走它自己的工厂方法，不经过这里。
   *
   * @param id 账本的标识，由应用生成（决策 13）
   * @param enabledCurrencyId 人民币那一行的标识，由应用生成（决策 13，ledger_currencies 的主键）
   * @param ownerUserId 归属的用户，注册的用户自己
   * @param createdBy 创建人，注册的用户自己，必填
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static Ledger createPersonal(
      UUID id, UUID enabledCurrencyId, UUID ownerUserId, UUID createdBy, Instant now) {
    Objects.requireNonNull(createdBy, "创建人不能为空");
    EnabledCurrency cny = new EnabledCurrency(enabledCurrencyId, DEFAULT_BASE_CURRENCY);
    return create(
        id,
        LedgerType.PERSONAL,
        DEFAULT_NAME,
        DEFAULT_ICON,
        DEFAULT_BASE_CURRENCY,
        Set.of(cny),
        ownerUserId,
        null,
        createdBy,
        now);
  }

  /**
   * 建家庭账本（FS-ACC-03 处理逻辑，设计 1.4 节）：名称取家庭的名称，图标 {@code default}， 本位币和启用的币种都是人民币，状态正常，归属用户为空。
   *
   * <p>创建人必填：建家庭的人（管理员）在创建家庭的编排里建的（FS-ACC-03）。 有没有资格建（当前用户的家庭、家庭是不是已在）由调用方核对。
   *
   * @param id 账本的标识，由应用生成（决策 13）
   * @param enabledCurrencyId 人民币那一行的标识，由应用生成（决策 13，ledger_currencies 的主键）
   * @param familyId 归属的家庭
   * @param name 名称，取家庭的名称（不超过 20 个字）
   * @param createdBy 创建人，建家庭的人，必填
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static Ledger createFamily(
      UUID id, UUID enabledCurrencyId, UUID familyId, String name, UUID createdBy, Instant now) {
    Objects.requireNonNull(name, "名称不能为空");
    Objects.requireNonNull(familyId, "归属的家庭不能为空");
    Objects.requireNonNull(createdBy, "创建人不能为空");
    EnabledCurrency cny = new EnabledCurrency(enabledCurrencyId, DEFAULT_BASE_CURRENCY);
    return create(
        id,
        LedgerType.FAMILY,
        name,
        DEFAULT_ICON,
        DEFAULT_BASE_CURRENCY,
        Set.of(cny),
        null,
        familyId,
        createdBy,
        now);
  }

  /**
   * 通用的构造：不变量在这里核对（LGR-U02）。两个公开的工厂（{@link #createPersonal}、{@link #createFamily}）都走它。
   *
   * <p>启用的币种必须包含本位币；传入的币种会接进这本账本。
   */
  static Ledger create(
      UUID id,
      LedgerType type,
      String name,
      String icon,
      String baseCurrency,
      Set<EnabledCurrency> enabledCurrencies,
      UUID ownerUserId,
      UUID familyId,
      UUID createdBy,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(type, "账本类型不能为空");
    Objects.requireNonNull(name, "名称不能为空");
    Objects.requireNonNull(icon, "图标不能为空");
    Objects.requireNonNull(baseCurrency, "本位币不能为空");
    Objects.requireNonNull(enabledCurrencies, "启用的币种不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    checkOwnership(type, ownerUserId, familyId);
    checkBaseCurrencyIsEnabled(baseCurrency, enabledCurrencies);
    Ledger ledger = new Ledger();
    ledger.id = id;
    ledger.type = type;
    ledger.name = name;
    ledger.icon = icon;
    ledger.baseCurrency = baseCurrency;
    ledger.status = LedgerStatus.ACTIVE;
    ledger.ownerUserId = ownerUserId;
    ledger.familyId = familyId;
    ledger.createdBy = createdBy;
    ledger.createdAt = now;
    ledger.updatedAt = now;
    ledger.enabledCurrencies = new LinkedHashSet<>();
    for (EnabledCurrency currency : enabledCurrencies) {
      currency.attachTo(ledger, now);
      ledger.enabledCurrencies.add(currency);
    }
    return ledger;
  }

  public UUID getId() {
    return id;
  }

  public LedgerType getType() {
    return type;
  }

  public String getName() {
    return name;
  }

  public String getIcon() {
    return icon;
  }

  public String getBaseCurrency() {
    return baseCurrency;
  }

  /**
   * 启用的币种的代码（设计 2.2 节接口里的 enabledCurrencies）。返回的是只读副本； 次序是聚合集合里的次序（已有的币种在先、新启用的追加在末尾， {@code
   * changeSettings} 的口径），响应层的输出排序在账本设置的任务里钉死。
   */
  public Set<String> getEnabledCurrencies() {
    Set<String> codes =
        enabledCurrencies.stream()
            .map(EnabledCurrency::getCurrencyCode)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    return Collections.unmodifiableSet(codes);
  }

  public LedgerStatus getStatus() {
    return status;
  }

  /** 归属的用户，家庭账本为空。 */
  public Optional<UUID> getOwnerUserId() {
    return Optional.ofNullable(ownerUserId);
  }

  /** 归属的家庭，个人账本为空。 */
  public Optional<UUID> getFamilyId() {
    return Optional.ofNullable(familyId);
  }

  /**
   * 删除账本（逻辑删除，设计 1.4 节；解散家庭时由家庭的应用服务调）： 状态正常时变成已删除、修改时间取传入的时刻；已经是已删除时不做任何事（FAM-U25，重复的删除是幂等的）。
   * 别的字段不改。
   */
  public void delete(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == LedgerStatus.DELETED) {
      return;
    }
    status = LedgerStatus.DELETED;
    updatedAt = now;
  }

  /**
   * 改账本设置（F-005 的设计 1.3 节；SET-U01 到 SET-U03）：只改启用的币种——传入的集合整体替换现有的， 集合里没有的 {@link EnabledCurrency}
   * 从聚合移掉（{@code orphanRemoval = true} 随保存删行）， 新加的追加到集合末尾（保留原来的次序、已有的不重复加）；类型、名称、图标、归属、本位币、状态都不碰。
   *
   * <p>本位币不在传入的集合里时抛 {@link LedgerSettingsException}（挂 {@code SET_BASE_CURRENCY_NOT_ENABLED}）—— 判定按
   * {@code checkBaseCurrencyIsEnabled} 的口径、在改任何字段之前（对象不变），但不复用它本身： 它抛的 {@code
   * IllegalArgumentException} 会被 {@code GlobalExceptionHandler} 兜成 500， 这里要的是 422。字典的核对（{@code
   * SET_CURRENCY_NOT_FOUND}）、排它锁、编排、审计和 {@code rename} 都在账本设置的应用服务里（F-005 的账本设置任务）。
   *
   * @param enabledCurrencies 启用的币种的代码，整体替换；必须含本位币
   * @param now 修改的时刻，修改时间取它
   */
  public void changeSettings(Set<String> enabledCurrencies, Instant now) {
    Objects.requireNonNull(enabledCurrencies, "启用的币种不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (!enabledCurrencies.contains(baseCurrency)) {
      throw new LedgerSettingsException(SetErrorCode.SET_BASE_CURRENCY_NOT_ENABLED, "本位币必须在启用的币种里");
    }
    this.enabledCurrencies.removeIf(
        currency -> !enabledCurrencies.contains(currency.getCurrencyCode()));
    Set<String> kept =
        this.enabledCurrencies.stream()
            .map(EnabledCurrency::getCurrencyCode)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    for (String currencyCode : enabledCurrencies) {
      if (!kept.contains(currencyCode)) {
        EnabledCurrency currency = new EnabledCurrency(UuidV7Generator.next(now), currencyCode);
        currency.attachTo(this, now);
        this.enabledCurrencies.add(currency);
      }
    }
    this.updatedAt = now;
  }

  /**
   * 改名称（F-005 的设计 1.3 节；决策 16；SET-U04）：家庭账本的名称随家庭改名用——{@code FamilyService.update} 在家庭保存之后经 {@code
   * LedgerService.renameFamilyLedger} 调它（锁的次序是家庭行在前、账本行在后，设计 1.6 节）。
   * 个人账本不开放改名不是聚合的规则（聚合不知道自己该不该改名），是“没有入口”： 设置的请求对象没有名称字段、{@code renameFamilyLedger} 只按家庭找账本。
   *
   * <p>名称核对照 {@code Category.checkName} 的写法：去掉首尾空白后非空、不超过 20 个字（列 {@code varchar(20)}，V0006）；
   * 核对不过时抛 {@code DomainException}（挂 {@code VALIDATION_FAILED}，明细 {@code name}/{@code
   * NOT_BLANK}、{@code SIZE}），对象不变； 通过时 {@code name}、{@code updatedAt} 改，其余不碰。
   *
   * @param name 新名称，去掉首尾空白后非空、最多 20 个码点
   * @param now 修改的时刻，修改时间取它
   */
  public void rename(String name, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.name = checkName(name);
    this.updatedAt = now;
  }

  /** 创建人，系统生成的示例账本为空。 */
  public Optional<UUID> getCreatedBy() {
    return Optional.ofNullable(createdBy);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  /** 聚合是否还没有保存过：仓储的实现用它决定 persist 还是 merge（主键由应用赋值，决策 13）。 */
  public boolean isNew() {
    return !persisted;
  }

  @PrePersist
  void onCreate() {
    persisted = true;
  }

  /** 从数据库读出时不经过构造方法，“已保存”的标记要在这里补回来。 */
  @PostLoad
  void onLoad() {
    persisted = true;
  }

  /** 归属要和类型一致（LGR-U02）：家庭账本必须有归属家庭、不归属用户；个人账本（示例账本同）相反。 数据库的 CHECK 约束兜底（设计 3.2 节）。 */
  private static void checkOwnership(LedgerType type, UUID ownerUserId, UUID familyId) {
    if (type == LedgerType.FAMILY) {
      if (familyId == null || ownerUserId != null) {
        throw new IllegalArgumentException("家庭账本必须有归属家庭，且不能归属用户");
      }
      return;
    }
    if (ownerUserId == null || familyId != null) {
      throw new IllegalArgumentException("个人账本必须有归属用户，且不能归属家庭");
    }
  }

  /** 本位币必须在启用的币种里（LGR-U02）。 */
  private static void checkBaseCurrencyIsEnabled(
      String baseCurrency, Set<EnabledCurrency> enabledCurrencies) {
    boolean enabled =
        enabledCurrencies.stream()
            .map(EnabledCurrency::getCurrencyCode)
            .anyMatch(baseCurrency::equals);
    if (!enabled) {
      throw new IllegalArgumentException("本位币必须在启用的币种里");
    }
  }

  /** 核对名称：去掉首尾空白后 1 到 20 个字（列 varchar(20)，V0006；接口边缘还有 Bean Validation 兜着，这里再拦一遍）。 */
  private static String checkName(String name) {
    Objects.requireNonNull(name, "名称不能为空");
    String trimmed = name.trim();
    if (trimmed.isBlank()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称不能为空",
          List.of(new ErrorDetail("name", "NOT_BLANK", "名称不能为空")));
    }
    if (trimmed.codePointCount(0, trimmed.length()) > NAME_MAX_CODE_POINTS) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称最多 20 个字",
          List.of(new ErrorDetail("name", "SIZE", "名称最多 20 个字")));
    }
    return trimmed;
  }
}
