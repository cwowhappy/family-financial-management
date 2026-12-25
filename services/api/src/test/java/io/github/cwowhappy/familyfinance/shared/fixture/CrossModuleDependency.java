package io.github.cwowhappy.familyfinance.shared.fixture;

import io.github.cwowhappy.familyfinance.architecture.fixture.violation.domain.ViolatingDomain;

/**
 * 故意违反“模块只公开它的应用层”和“共享内核不依赖业务模块”，只给 {@code ArchitectureRulesTest} 用。
 *
 * <p>不要照着写。
 */
public final class CrossModuleDependency {

  private CrossModuleDependency() {}

  public static class ReachingIntoAnotherModule {
    public ViolatingDomain.DependsOnApplication entity;
  }
}
