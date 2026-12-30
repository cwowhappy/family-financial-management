package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.resource.beans.spi.ManagedBeanRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 属性转换器的装配：它由 Hibernate 实例化，本测试走 Hibernate 真实的那条路——经 {@code ManagedBeanRegistry.getBean(...)} 取实例
 * （这一步就是 Hibernate 的 {@code AttributeConverterBean} 取转换器的路径），Spring Boot 自动注册的 {@code
 * SpringBeanContainer} 让 Spring 创建它并构造注入 {@link FieldCipher}。钉的是计划 Task 1 步骤第 2 条“先试 Spring 的
 * BeanContainer”的结论，没有用例编号；转换器随 {@code User} 实体真正读写的验证（ENC-D01/D02）在 Task 3。
 */
@IntegrationTest
class PhoneNumberCipherConverterIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的固定假号（夹具约定：139 开头的假号段），规范形式是 E.164。 */
  private static final String PHONE = "+8613900000002";

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Autowired private FieldCipher fieldCipher;

  @Test
  @DisplayName(
      "属性转换器由 Hibernate 经 BeanContainer 创建并构造注入 FieldCipher，加解密走它（计划 Task 1 的 BeanContainer 验证）")
  void converterIsCreatedThroughTheBeanContainerAndInjectsTheFieldCipher() {
    ManagedBeanRegistry registry =
        entityManagerFactory
            .unwrap(SessionFactoryImplementor.class)
            .getServiceRegistry()
            .getService(ManagedBeanRegistry.class);
    PhoneNumberCipherConverter converter =
        registry.getBean(PhoneNumberCipherConverter.class).getBeanInstance();

    // 构造注入成立：转换器持有的就是装配里的 FieldCipher——写库出来的是三段式的列值，且能被同一个 bean 解开
    String stored = converter.convertToDatabaseColumn(PhoneNumber.of("13900000002"));
    assertThat(stored.split(":", -1)).hasSize(3);
    assertThat(fieldCipher.decrypt(stored)).isEqualTo(PHONE);

    // 读库走同一个 cipher：列值变回值对象
    assertThat(converter.convertToEntityAttribute(stored).value()).isEqualTo(PHONE);

    // null 两个方向都进出 null
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }
}
