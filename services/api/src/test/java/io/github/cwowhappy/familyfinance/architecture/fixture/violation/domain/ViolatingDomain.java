package io.github.cwowhappy.familyfinance.architecture.fixture.violation.domain;

import io.github.cwowhappy.familyfinance.architecture.fixture.violation.application.ViolatingApplication;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import java.math.BigDecimal;
import org.springframework.context.ApplicationContext;

/**
 * 故意违反规则的领域类，只给 {@code ArchitectureRulesTest} 用：验证架构规则拦得住。
 *
 * <p>不要照着写。正确的写法看 {@code sample} 目录。
 */
public final class ViolatingDomain {

  private ViolatingDomain() {}

  /** 违反“领域层不依赖任何外层”。 */
  public static class DependsOnApplication {
    public ViolatingApplication.TouchesServlet useCase;
  }

  /** 违反“领域层不依赖框架”。 */
  public static class DependsOnFramework {
    public ApplicationContext context;
  }

  /** 违反“仓储的实现在基础设施层”。 */
  public static class MisplacedRepositoryImpl {}

  /** 违反“领域异常定义在 domain/exception 下”。 */
  public static class MisplacedException extends DomainException {
    public MisplacedException() {
      super(() -> "FIXTURE_MISPLACED", "故意放错位置的异常");
    }
  }

  /** 违反“金额不经过浮点数”。 */
  public static class BuildsMoneyFromDouble {
    public BigDecimal amount() {
      return new BigDecimal(1.5);
    }
  }
}
