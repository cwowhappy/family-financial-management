package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 手机号的属性转换器：不起上下文，直接构造转换器喂假的 {@link FieldCipher}。用例是 ENC-U01 的转换器一半（需求第 40 条；设计 1.3 节），见
 * test-cases/加密与盲索引.md。
 */
class PhoneNumberCipherConverterTest {

  private final RecordingCipher cipher = new RecordingCipher();

  private final PhoneNumberCipherConverter converter = new PhoneNumberCipherConverter(cipher);

  @Test
  @DisplayName("写库：值对象变成 cipher.encrypt 的结果，喂给 cipher 的是规范形式")
  void convertsToCiphertextThroughTheCipher() {
    String stored = converter.convertToDatabaseColumn(PhoneNumber.of("13812345678"));

    assertThat(cipher.encryptedInput).isEqualTo("+8613812345678");
    assertThat(stored).isEqualTo("1:iv:密文");
  }

  @Test
  @DisplayName("写库：null 进 null 出")
  void passesNullThroughWhenWriting() {
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(cipher.encryptedInput).isNull();
  }

  @Test
  @DisplayName("读库：cipher.decrypt 的结果变成值对象（业务代码不接触密文）")
  void convertsFromCiphertextThroughTheCipher() {
    cipher.decryptResult = "+8613900000001";

    PhoneNumber phone = converter.convertToEntityAttribute("1:iv:密文");

    assertThat(cipher.decryptedInput).isEqualTo("1:iv:密文");
    assertThat(phone.value()).isEqualTo("+8613900000001");
  }

  @Test
  @DisplayName("读库：null 进 null 出；解出来的值不是 E.164 形式时抛 IllegalArgumentException")
  void passesNullThroughAndRejectsNonCanonicalValuesWhenReading() {
    assertThat(converter.convertToEntityAttribute(null)).isNull();
    assertThat(cipher.decryptedInput).isNull();

    cipher.decryptResult = "13812345678";
    assertThatIllegalArgumentException()
        .isThrownBy(() -> converter.convertToEntityAttribute("1:iv:密文"));
  }

  /** 记录参数、返回固定值的假实现：只验证转换器的委托，不验证加解密本身（那是 AesGcmFieldCipherTest 的事）。 */
  private static final class RecordingCipher implements FieldCipher {

    private String encryptedInput;

    private String decryptedInput;

    private String decryptResult = "+8613812345678";

    @Override
    public String encrypt(String plaintext) {
      this.encryptedInput = plaintext;
      return "1:iv:密文";
    }

    @Override
    public String decrypt(String stored) {
      this.decryptedInput = stored;
      return decryptResult;
    }

    @Override
    public String blindIndex(String normalized) {
      return "盲索引";
    }
  }
}
