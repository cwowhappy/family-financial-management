package io.github.cwowhappy.familyfinance.architecture.fixture.violation.infrastructure;

/** 故意违反规则的基础设施层类，只给 {@code ArchitectureRulesTest} 用。不要照着写。 */
public final class ViolatingInfrastructure {

  private ViolatingInfrastructure() {}

  /** 基础设施层类的样例，供别的类依赖。 */
  public static class Adapter {}

  /** 违反“仓储的接口在领域层”。 */
  public interface MisplacedRepository {}
}
