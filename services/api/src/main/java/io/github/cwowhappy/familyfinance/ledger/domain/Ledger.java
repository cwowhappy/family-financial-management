package io.github.cwowhappy.familyfinance.ledger.domain;

import io.github.cwowhappy.familyfinance.shared.domain.MicrosecondClock;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;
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

  /** 归属的家庭，个人账本为空。families 表到 F-004 才建，现在没有外键（设计 3.2 节）。 */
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

  /** 取当前时间用的时钟。不保存。 */
  @Transient private transient Clock clock;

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
   * @param now 创建的时刻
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
   * 通用的构造：不变量在这里核对（LGR-U02）。家庭账本的创建随 F-004 使用，现在只在包内。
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
    // 创建时的时钟固定在 now 上：首次保存时 @PrePersist 重算出的时间就是创建那一刻；更新用的时钟由 @PostLoad 补回
    ledger.clock = Clock.fixed(now, ZoneOffset.UTC);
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

  /** 启用的币种的代码（设计 2.2 节接口里的 enabledCurrencies）。返回的是只读副本。 */
  public Set<String> getEnabledCurrencies() {
    return enabledCurrencies.stream()
        .map(EnabledCurrency::getCurrencyCode)
        .collect(Collectors.toUnmodifiableSet());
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

  /** 创建人，系统生成的示例账本为空。 */
  public Optional<UUID> getCreatedBy() {
    return Optional.ofNullable(createdBy);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  /** 聚合是否还没有保存过：仓储的实现用它决定 persist 还是 merge（主键由应用赋值，决策 13）。 */
  public boolean isNew() {
    return !persisted;
  }

  @PrePersist
  void onCreate() {
    createdAt = Instant.now(clock);
    updatedAt = createdAt;
    persisted = true;
  }

  @PreUpdate
  void onUpdate() {
    updatedAt = Instant.now(clock);
  }

  /** 从数据库读出时不经过构造方法，时钟要在这里补回来，否则修改之后保存会出错。 */
  @PostLoad
  void onLoad() {
    clock = new MicrosecondClock(Clock.systemUTC());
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
}
