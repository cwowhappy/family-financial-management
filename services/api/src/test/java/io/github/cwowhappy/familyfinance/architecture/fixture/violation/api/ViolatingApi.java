package io.github.cwowhappy.familyfinance.architecture.fixture.violation.api;

import io.github.cwowhappy.familyfinance.architecture.fixture.violation.domain.ViolatingDomain;
import io.github.cwowhappy.familyfinance.architecture.fixture.violation.infrastructure.ViolatingInfrastructure;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSearchPage;

/** 故意违反规则的接口层类，只给 {@code ArchitectureRulesTest} 用。不要照着写。 */
public final class ViolatingApi {

  private ViolatingApi() {}

  /** 接口层类的样例，供别的类依赖。 */
  public static class Controller {}

  /** 违反“接口层不碰领域模型”。 */
  public static class TouchesDomain {
    public ViolatingDomain.DependsOnApplication entity;
  }

  /** 违反“接口层不碰领域模型”的另一种：放行名单之外的领域 record（包着实体的 {@code TransactionSearchPage}） 也不许出现在接口层。 */
  public static class TouchesOffListRecord {
    public TransactionSearchPage searchPage;
  }

  /** 违反“接口层不依赖基础设施层和配置”。 */
  public static class DependsOnInfrastructure {
    public ViolatingInfrastructure.Adapter adapter;
  }
}
