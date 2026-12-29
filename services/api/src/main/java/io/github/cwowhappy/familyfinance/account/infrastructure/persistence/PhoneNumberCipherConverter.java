package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 手机号的属性转换器：写库加密、读库解密（需求第 40 条；设计 1.3 节）。业务代码只见 {@link PhoneNumber} 值对象，加解密只发生在这里。
 *
 * <p>转换器由 Hibernate 经 {@code BeanContainer}（Spring Boot 4.1.4 自动注册成 {@code
 * SpringBeanContainer}）实例化： 类里声明的构造器恰好这一个带参的，Spring 创建它时自动注入上下文里的 {@link FieldCipher} bean，没有静态状态。
 *
 * <p>{@code autoApply}：对实体上全部 {@link PhoneNumber} 类型的属性自动生效（现在只有 {@code User.phone} 一个）。 实体上不写
 * {@code @Convert(converter = ...)}——那要在领域层的 {@code User} 上引用基础设施层的类，违反架构规则 的“领域层不依赖任何外层”（{@code
 * ArchitectureRules} 连注解的成员也查；任务说明里“User.phone 上挂 {@code @Convert}”的写法因此调整为 autoApply，实现报告里已申报）。
 *
 * <p>两个工厂各管一种形式：写库加密的是 {@link PhoneNumber#value()} 的 E.164 规范形式，读库用 {@link PhoneNumber#ofE164}
 * 构造，互相不放宽。
 */
@Converter(autoApply = true)
public class PhoneNumberCipherConverter implements AttributeConverter<PhoneNumber, String> {

  private final FieldCipher cipher;

  public PhoneNumberCipherConverter(FieldCipher cipher) {
    this.cipher = cipher;
  }

  @Override
  public String convertToDatabaseColumn(PhoneNumber attribute) {
    return attribute == null ? null : cipher.encrypt(attribute.value());
  }

  @Override
  public PhoneNumber convertToEntityAttribute(String dbData) {
    return dbData == null ? null : PhoneNumber.ofE164(cipher.decrypt(dbData));
  }
}
