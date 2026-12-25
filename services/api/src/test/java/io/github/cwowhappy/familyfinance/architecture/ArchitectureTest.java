package io.github.cwowhappy.familyfinance.architecture;

import static io.github.cwowhappy.familyfinance.architecture.ArchitectureRules.rulesFor;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * 主代码遵守架构规则。规则在 {@link ArchitectureRules}，违反了这里的测试就失败。
 *
 * <p>只检查主代码。测试代码里有专门用来验证接口和规则的类，不受这些规则的约束。
 */
class ArchitectureTest {

  private static final JavaClasses PRODUCTION_CODE =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages(ArchitectureRules.ROOT);

  @TestFactory
  @DisplayName("主代码遵守架构规则")
  Stream<DynamicTest> productionCodeFollowsTheRules() {
    return rulesFor(PRODUCTION_CODE).entrySet().stream()
        .map(rule ->
            DynamicTest.dynamicTest(rule.getKey(), () -> rule.getValue().check(PRODUCTION_CODE)));
  }
}
