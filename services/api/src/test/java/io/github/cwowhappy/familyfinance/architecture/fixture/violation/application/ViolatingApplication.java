package io.github.cwowhappy.familyfinance.architecture.fixture.violation.application;

import io.github.cwowhappy.familyfinance.architecture.fixture.violation.api.ViolatingApi;
import io.github.cwowhappy.familyfinance.architecture.fixture.violation.infrastructure.ViolatingInfrastructure;
import jakarta.servlet.http.HttpServletRequest;

/** 故意违反规则的应用层类，只给 {@code ArchitectureRulesTest} 用。不要照着写。 */
public final class ViolatingApplication {

  private ViolatingApplication() {}

  /** 违反“应用层不依赖接口层和基础设施层”。 */
  public static class DependsOnOuterLayers {
    public ViolatingApi.Controller controller;
    public ViolatingInfrastructure.Adapter adapter;
  }

  /** 违反“应用层里没有基础设施的细节”。 */
  public static class TouchesServlet {
    public HttpServletRequest request;
  }
}
