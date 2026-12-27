package io.github.cwowhappy.familyfinance.architecture;

import static io.github.cwowhappy.familyfinance.architecture.ArchitectureRules.rulesFor;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import io.github.cwowhappy.familyfinance.architecture.fixture.allowed.api.AllowedApiReferences;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 规则本身的测试。一条规则如果写错了包名，或者检查不到任何类，它会一直通过，形同虚设。
 *
 * <p>所以用一组故意违规的类（{@code fixture.violation} 和 {@code shared.fixture}）验证：每条规则都至少拦得住一处。
 */
class ArchitectureRulesTest {

  private static final JavaClasses VIOLATIONS =
      new ClassFileImporter()
          .importPackages(
              ArchitectureRules.ROOT + ".architecture.fixture",
              ArchitectureRules.ROOT + ".shared.fixture");

  @TestFactory
  @DisplayName("每条规则都拦得住至少一处违规")
  Stream<DynamicTest> everyRuleCatchesAViolation() {
    return rulesFor(VIOLATIONS).entrySet().stream()
        .map(rule -> DynamicTest.dynamicTest(rule.getKey(), () -> assertCatches(rule.getValue())));
  }

  @Test
  @DisplayName("接口层的放行名单之外的领域 record 照样拦得住（包着实体的 TransactionSearchPage）")
  void apiRuleCatchesDomainRecordsOutsideTheAllowlist() {
    EvaluationResult result =
        ArchitectureRules.apiDoesNotTouchTheDomainModel().evaluate(VIOLATIONS);

    assertThat(result.hasViolation()).isTrue();
    assertThat(result.getFailureReport().toString()).contains("TouchesOffListRecord");
  }

  @Test
  @DisplayName("放行名单上的值对象和取值枚举不拦（TransactionFilter、TransactionType）")
  void apiRuleAllowsListedValueObjectsAndEnums() {
    JavaClasses only = new ClassFileImporter().importClasses(AllowedApiReferences.class);

    assertThat(ArchitectureRules.apiDoesNotTouchTheDomainModel().evaluate(only).hasViolation())
        .isFalse();
  }

  private static void assertCatches(ArchRule rule) {
    assertThat(rule.evaluate(VIOLATIONS).hasViolation())
        .as("规则没有拦住任何违规，可能写错了：%s", rule.getDescription())
        .isTrue();
  }
}
