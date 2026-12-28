package io.github.cwowhappy.familyfinance.architecture;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.lang.ArchRule;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 架构规则，来自 standards/代码规范.md 的 2.2、3.3 到 3.10 和 docs/technical/总体架构.md 第 3 章。
 *
 * <p>规则和检查分开：{@link ArchitectureTest} 用它检查主代码，{@link ArchitectureRulesTest}
 * 用故意违规的类验证每条规则都拦得住。改了规则，这两个测试都会提醒。
 */
final class ArchitectureRules {

  static final String ROOT = "io.github.cwowhappy.familyfinance";

  static final String DOMAIN = ROOT + "..domain..";

  static final String APPLICATION = ROOT + "..application..";

  static final String API = ROOT + "..api..";

  static final String INFRASTRUCTURE = ROOT + "..infrastructure..";

  static final String CONFIG = ROOT + "..config..";

  /** shared 是共享内核，不是业务模块。 */
  static final String SHARED = ROOT + ".shared";

  /** 领域异常要穿过各层，最后由接口层的处理器转换成响应，所以它对接口层是公开的。 */
  static final String SHARED_EXCEPTIONS = SHARED + ".domain.exception";

  /**
   * 接口层放行的领域值对象的全限定名，依据是代码规范 3.6 第 2 条原文："Controller 只接收和返回 DTO， 不直接接收或返回领域对象（实体）"——实体不放行，
   * 名单上的值对象放行。现在只有流水查找的条件 {@code TransactionFilter}：它在接口边缘组装好交给应用服务（F-003 设计 1.4、2.3 节）； 枚举（例如查询参数
   * {@code type} 上的 {@code TransactionType}）是接口上的取值，不在名单里管（见 {@link
   * #apiDoesNotTouchTheDomainModel}）。要加就改这张名单。
   *
   * <p>口径已随技术设计确认（2026-12-28）：按《代码规范》3.5 第 5 条、3.6 第 2 条——接口层的入参是 {@code
   * XxxRequest}、不碰领域模型，例外是领域里的枚举和这张名单上的 值对象；《代码规范》文档本身的补句在设计第 6 章的清单里（Task 18 的文档同步）。
   */
  static final Set<String> API_VISIBLE_VALUE_OBJECTS =
      Set.of("io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter");

  private ArchitectureRules() {}

  /** 针对一组类的全部规则。键是规则的名字，也是测试的名字。 */
  static Map<String, ArchRule> rulesFor(JavaClasses code) {
    Map<String, ArchRule> rules = new LinkedHashMap<>();
    rules.put("领域层不依赖任何外层", domainDoesNotDependOnOuterLayers());
    rules.put("领域层不依赖框架", domainIsFreeOfFrameworks());
    rules.put("应用层不依赖接口层和基础设施层", applicationDoesNotDependOnApiOrInfrastructure());
    rules.put("应用层里没有基础设施的细节", applicationHasNoInfrastructureDetails());
    rules.put("接口层不碰领域模型", apiDoesNotTouchTheDomainModel());
    rules.put("接口层不依赖基础设施层和配置", apiDoesNotDependOnInfrastructureOrConfig());
    rules.put("仓储的接口在领域层", repositoryInterfacesLiveInDomain());
    rules.put("仓储的实现在基础设施层", repositoryImplementationsLiveInInfrastructure());
    rules.put("领域异常定义在 domain/exception 下", domainExceptionsLiveInDomainExceptionPackage());
    rules.put("金额不经过浮点数", neverBuildsBigDecimalFromDouble());
    // 模块的规则按代码里实际有的模块生成，一个模块两条
    for (String module : modulesIn(code)) {
      rules.put("模块 " + module + " 只公开它的应用层", moduleOnlyExposesItsApplicationLayer(module));
      rules.put("共享内核不依赖模块 " + module, sharedDoesNotDependOnModule(module));
    }
    return Collections.unmodifiableMap(rules);
  }

  /** 代码规范 3.3 第 1 条：依赖的方向是 api → application → domain ← infrastructure。 */
  static ArchRule domainDoesNotDependOnOuterLayers() {
    return noClasses()
        .that()
        .resideInAPackage(DOMAIN)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(API, APPLICATION, INFRASTRUCTURE, CONFIG)
        .because("领域层是核心，不依赖任何外层的包（代码规范 3.3）");
  }

  /** 代码规范 3.7 第 5 条：领域模型上可以直接用 JPA 的注解，但不依赖 Spring、Jackson 这些组件。 */
  static ArchRule domainIsFreeOfFrameworks() {
    return noClasses()
        .that()
        .resideInAPackage(DOMAIN)
        .should()
        .dependOnClassesThat(
            resideInAnyPackage(
                    "org.springframework..",
                    "jakarta.servlet..",
                    "org.hibernate..",
                    "tools.jackson..",
                    "com.fasterxml.jackson..")
                .and(resideOutsideOfPackage("org.hibernate.annotations..")))
        .because(
            "领域模型只可以用 JPA 的注解（jakarta.persistence）和 Hibernate 的注解（例如主键的"
                + " UuidGenerator），不可以依赖框架的其它部分（代码规范 3.7）");
  }

  /** 代码规范 3.3 第 1 条、3.5 第 3 条：应用服务只依赖领域层的接口，不感知具体的技术。 */
  static ArchRule applicationDoesNotDependOnApiOrInfrastructure() {
    // M0 的主代码里还没有应用层：允许暂时没有可检查的类，等代码出现后自动生效
    return noClasses()
        .that()
        .resideInAPackage(APPLICATION)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(API, INFRASTRUCTURE, CONFIG)
        .because("应用层只编排用例，通过领域层的接口（仓储、网关）使用外层的能力（代码规范 3.5）")
        .allowEmptyShould(true);
  }

  /** 代码规范 3.5 第 4 条：应用服务里没有基础设施的细节。 */
  static ArchRule applicationHasNoInfrastructureDetails() {
    // M0 的主代码里还没有应用层：允许暂时没有可检查的类，等代码出现后自动生效
    return noClasses()
        .that()
        .resideInAPackage(APPLICATION)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "jakarta.servlet..",
            "org.springframework.web..",
            "org.springframework.jdbc..",
            "org.springframework.data..",
            "org.springframework.security..",
            "tools.jackson..",
            "com.fasterxml.jackson..")
        .because("发 HTTP、读写文件、访问数据库这些都在基础设施层的适配器里（代码规范 3.5）")
        .allowEmptyShould(true);
  }

  /**
   * 代码规范 3.6 第 2 条原文："Controller 只接收和返回 DTO，不直接接收或返回领域对象（实体）。" 领域里除"枚举"和 {@link
   * #API_VISIBLE_VALUE_OBJECTS} 名单上的值对象之外的一切（实体、仓储接口、领域服务、领域异常，名单之外的 record——包括包着实体的）， 都不得出现在接口层；
   * {@code shared.domain.exception} 的豁免见它自己的常量说明。
   */
  static ArchRule apiDoesNotTouchTheDomainModel() {
    return noClasses()
        .that()
        .resideInAPackage(API)
        .should()
        .dependOnClassesThat(
            resideInAnyPackage(DOMAIN)
                .and(resideOutsideOfPackage(SHARED_EXCEPTIONS))
                .and(notOnTheApiAllowlist()))
        .because("Controller 只接收和返回 DTO，不直接接收或返回领域对象（实体；代码规范 3.6 第 2 条）");
  }

  /** 名单之外又不是枚举的领域类：实体、仓储接口、领域服务、领域异常，以及名单之外的 record 都在内。 */
  private static DescribedPredicate<JavaClass> notOnTheApiAllowlist() {
    return new DescribedPredicate<>("不在接口层放行名单上（也不是枚举）") {
      @Override
      public boolean test(JavaClass javaClass) {
        return !javaClass.isEnum() && !API_VISIBLE_VALUE_OBJECTS.contains(javaClass.getName());
      }
    };
  }

  /** 代码规范 3.3 第 1 条：接口层只和应用层打交道。 */
  static ArchRule apiDoesNotDependOnInfrastructureOrConfig() {
    return noClasses()
        .that()
        .resideInAPackage(API)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(INFRASTRUCTURE, CONFIG)
        .because("接口层只和应用层打交道（代码规范 3.3）");
  }

  /** 代码规范 3.9：仓储的接口定义在领域层。 */
  static ArchRule repositoryInterfacesLiveInDomain() {
    // M0 的主代码里还没有仓储：允许暂时没有可检查的类，等代码出现后自动生效
    return classes()
        .that()
        .areInterfaces()
        .and()
        .haveSimpleNameEndingWith("Repository")
        .should()
        .resideInAPackage(DOMAIN)
        .because("仓储是领域的持久化契约（代码规范 3.9）")
        .allowEmptyShould(true);
  }

  /** 代码规范 3.9：仓储的实现放在基础设施层。 */
  static ArchRule repositoryImplementationsLiveInInfrastructure() {
    // M0 的主代码里还没有仓储：允许暂时没有可检查的类，等代码出现后自动生效
    return classes()
        .that()
        .haveSimpleNameEndingWith("RepositoryImpl")
        .should()
        .resideInAPackage(INFRASTRUCTURE)
        .because("实现里才有具体的技术（代码规范 3.9）")
        .allowEmptyShould(true);
  }

  /** 代码规范 3.10：领域异常属于领域层，放在 domain/exception 下。 */
  static ArchRule domainExceptionsLiveInDomainExceptionPackage() {
    // M0 的主代码里还没有业务的领域异常：允许暂时没有可检查的类，等代码出现后自动生效
    return classes()
        .that()
        .areAssignableTo(DomainException.class)
        .and()
        .doNotHaveFullyQualifiedName(DomainException.class.getName())
        .should()
        .resideInAPackage(ROOT + "..domain.exception..")
        .because("领域异常属于领域层（代码规范 3.10）")
        .allowEmptyShould(true);
  }

  /** 代码规范 2.2：金额一律用 BigDecimal，并且不经过浮点数。 */
  static ArchRule neverBuildsBigDecimalFromDouble() {
    return noClasses()
        .should()
        .callConstructor(BigDecimal.class, double.class)
        .orShould()
        .callMethod(BigDecimal.class, "valueOf", double.class)
        .because("金额一律用 BigDecimal，并且用字符串或 valueOf(long, scale) 构造（代码规范 2.2）");
  }

  /** 模块是根包下第一层的子包。shared 是共享内核，config 负责装配，都不算业务模块。 */
  private static Set<String> modulesIn(JavaClasses code) {
    return code.stream()
        .map(JavaClass::getPackageName)
        .filter(packageName -> packageName.startsWith(ROOT + "."))
        .map(packageName -> packageName.substring(ROOT.length() + 1).split("\\.")[0])
        .filter(module -> !module.equals("shared") && !module.equals("config"))
        .collect(Collectors.toCollection(TreeSet::new));
  }

  /** 代码规范 3.4 第 1、2 条：别的模块只能调用本模块应用层公开的服务，不碰它的其它三层。 */
  private static ArchRule moduleOnlyExposesItsApplicationLayer(String module) {
    String prefix = ROOT + "." + module;
    return noClasses()
        .that()
        .resideOutsideOfPackages(prefix + "..", CONFIG)
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            prefix + "..api..", prefix + "..domain..", prefix + "..infrastructure..")
        .because("模块 " + module + " 只公开它的应用层（代码规范 3.4）");
  }

  /** 代码规范 3.4 第 3 条：共享内核不依赖任何业务模块。 */
  private static ArchRule sharedDoesNotDependOnModule(String module) {
    return noClasses()
        .that()
        .resideInAPackage(SHARED + "..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(ROOT + "." + module + "..")
        .because("共享内核不依赖任何业务模块（代码规范 3.4）");
  }
}
