package io.github.cwowhappy.familyfinance.shared.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.config.FieldEncryptionConfig;
import io.github.cwowhappy.familyfinance.shared.application.FieldEncryptionProperties;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCryptoException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import javax.crypto.AEADBadTagException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 字段加密的实现和它的属性。用例是 ENC-U01 到 ENC-U04、ENC-U06、ENC-U08（需求第 34、35、40 条；决策 05；设计 1.3、5.2 节），见
 * test-cases/加密与盲索引.md。测试密钥用公开假值（性质同 ci-only-invite-code，出现在仓库源码里）。
 */
class AesGcmFieldCipherTest {

  /** 公开的假密钥 A：32 字节的 Base64（“0123456789abcdef” 重复两遍的 UTF-8/ASCII 字节）。 */
  private static final String KEY_A =
      Base64.getEncoder()
          .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.US_ASCII));

  /** 公开的假密钥 B：另一把 32 字节的 Base64（字母表的 ASCII 字节）。 */
  private static final String KEY_B =
      Base64.getEncoder()
          .encodeToString("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef".getBytes(StandardCharsets.US_ASCII));

  private final AesGcmFieldCipher cipher = cipherFor(KEY_A, 1, Map.of());

  @Test
  @DisplayName("加解密往返、列格式是“版本:初始向量:密文”三段、初始向量每次不同（ENC-U01）")
  void roundTripsAndProducesThreeBase64SegmentsWithFreshIv() {
    // ENC-U01（需求第 34、40 条；决策 05）：往返返回原文；版本段是十进制的 1，初始向量和密文段各是 Base64
    String stored = cipher.encrypt("+8613900000002");
    assertThat(cipher.decrypt(stored)).isEqualTo("+8613900000002");

    String[] segments = stored.split(":", -1);
    assertThat(segments).hasSize(3);
    assertThat(segments[0]).isEqualTo("1");
    assertThat(Base64.getDecoder().decode(segments[1])).hasSize(12);
    assertThatCode(() -> Base64.getDecoder().decode(segments[2])).doesNotThrowAnyException();

    // 12 字节的随机初始向量：同一明文两次加密的初始向量段不同（GCM 不复用“密钥+初始向量”的组合）
    String storedAgain = cipher.encrypt("+8613900000002");
    assertThat(storedAgain.split(":", -1)[1]).isNotEqualTo(segments[1]);
  }

  @Test
  @DisplayName("篡改密文段或初始向量段抛 FieldCryptoException，格式坏了同样抛（ENC-U02）")
  void tamperedOrMalformedStoredValuesThrowFieldCryptoException() {
    // ENC-U02（需求第 34 条；设计 1.3 节）：认证失败（密文或初始向量被改）包装 AEADBadTagException；
    // 格式不对（段数不对、版本不是十进制数字、Base64 解不开）和篡改同等对待，都不返回近似原文
    String stored = cipher.encrypt("+8613900000002");

    assertThatThrownBy(() -> cipher.decrypt(tamperSegment(stored, 2)))
        .isInstanceOf(FieldCryptoException.class)
        .hasCauseInstanceOf(AEADBadTagException.class)
        .hasMessageNotContaining("+8613900000002");
    assertThatThrownBy(() -> cipher.decrypt(tamperSegment(stored, 1)))
        .isInstanceOf(FieldCryptoException.class)
        .hasCauseInstanceOf(AEADBadTagException.class)
        .hasMessageNotContaining("+8613900000002");

    // 把三段砍成两段
    String twoSegments =
        stored.substring(stored.indexOf(':') + 1, stored.lastIndexOf(':'))
            + ":"
            + stored.substring(stored.lastIndexOf(':') + 1);
    assertThat(twoSegments.split(":", -1)).hasSize(2);
    assertThatThrownBy(() -> cipher.decrypt(twoSegments)).isInstanceOf(FieldCryptoException.class);

    // 版本不是十进制数字、密文段不是 Base64
    assertThatThrownBy(() -> cipher.decrypt("x:" + tamperSegment(stored, 1).substring(2)))
        .isInstanceOf(FieldCryptoException.class);
    assertThatThrownBy(() -> cipher.decrypt("1:abc@def:" + "abc@def"))
        .isInstanceOf(FieldCryptoException.class);
  }

  @Test
  @DisplayName("按版本选密钥：旧版本的列用 previousKeys 里的那把解开，版本不在配置里抛 IllegalStateException（ENC-U03）")
  void selectsKeyByVersionAndRejectsUnknownVersions() {
    // ENC-U03（需求第 34、40 条；补充说明第 8 条）：当前版本 2（密钥 B）、previousKeys 里版本 1（密钥 A）
    AesGcmFieldCipher rotated = cipherFor(KEY_B, 2, Map.of(1, KEY_A));

    // 用当前密钥加密的列“2:…”能解开；换当前版本后旧版本的列“1:…”（用密钥 A 加的）仍能解——轮换的准备做在格式和查找上
    String current = rotated.encrypt("+8613900000002");
    assertThat(current.split(":", -1)[0]).isEqualTo("2");
    assertThat(rotated.decrypt(current)).isEqualTo("+8613900000002");
    String legacy = cipherFor(KEY_A, 1, Map.of()).encrypt("+8613900000002");
    assertThat(rotated.decrypt(legacy)).isEqualTo("+8613900000002");

    // 版本 9 不在任何配置里：是配置问题，不是数据问题
    String unknownVersion = "9" + legacy.substring(legacy.indexOf(':'));
    assertThatIllegalStateException()
        .isThrownBy(() -> rotated.decrypt(unknownVersion))
        .withMessageContaining("9");

    // previousKeys 为空时对“2:…”的列解不开：版本 2 不在配置里
    AesGcmFieldCipher withoutPreviousKeys = cipherFor(KEY_A, 1, Map.of());
    assertThatIllegalStateException().isThrownBy(() -> withoutPreviousKeys.decrypt(current));
  }

  @Test
  @DisplayName("盲索引同一值恒同、不同值不同、和密钥绑定，输出 64 个十六进制字符（ENC-U04）")
  void blindIndexIsDeterministicValueSpecificAndKeyBound() {
    // ENC-U04（需求第 34 条；决策 05、06）：查重与唯一约束用的是同一个值
    assertThat(cipher.blindIndex("+8613900000002")).hasSize(64).matches("[0-9a-f]{64}");
    assertThat(cipher.blindIndex("+8613900000002")).isEqualTo(cipher.blindIndex("+8613900000002"));
    assertThat(cipher.blindIndex("+8613900000003"))
        .isNotEqualTo(cipher.blindIndex("+8613900000002"));

    // 换一把密钥：同一值的索引不同（索引和密钥绑定）
    assertThat(cipherFor(KEY_B, 1, Map.of()).blindIndex("+8613900000002"))
        .isNotEqualTo(cipher.blindIndex("+8613900000002"));
  }

  @Test
  @DisplayName("密钥不是 Base64、解出来不是 32 字节时构造抛 IllegalStateException，合法值成功且 keyVersion 缺省是 1（ENC-U06）")
  void propertiesRejectInvalidKeysAndDefaultKeyVersionToOne() {
    // ENC-U06（需求第 35 条；设计 1.3、5.2 节）：缺了或配错了在启动时炸出来，不等到第一条数据写坏
    assertThatIllegalStateException()
        .isThrownBy(() -> new FieldEncryptionProperties("abc@def!", 1, Map.of()))
        .withMessageContaining("FIELD_ENCRYPTION_KEY");
    String decodesTo31Bytes = Base64.getEncoder().encodeToString(new byte[31]);
    assertThatIllegalStateException()
        .isThrownBy(() -> new FieldEncryptionProperties(decodesTo31Bytes, 1, Map.of()))
        .withMessageContaining("32");

    FieldEncryptionProperties valid = new FieldEncryptionProperties(KEY_A, null, null);
    assertThat(valid.keyVersion()).isEqualTo(1);
    assertThat(valid.previousKeys()).isEmpty();
    assertThatCode(() -> new AesGcmFieldCipher(valid)).doesNotThrowAnyException();
  }

  @Test
  @DisplayName("ApplicationContextRunner：有合法密钥上下文起得来，空密钥起不来且原因指向密钥（ENC-U08）")
  void contextStartsWithAKeyAndFailsWithoutOne() {
    // ENC-U08（需求第 35 条；设计 1.3、5.2 节）：不起完整上下文，只装配字段加密的配置类
    ApplicationContextRunner runner =
        new ApplicationContextRunner().withUserConfiguration(FieldEncryptionConfig.class);

    runner
        .withPropertyValues("app.security.field-encryption.key=" + KEY_A)
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(FieldCipher.class);
        });

    runner
        .withPropertyValues("app.security.field-encryption.key=")
        .run(context -> {
          assertThat(context).hasFailed();
          // 失败原因指向密钥：构造的 IllegalStateException 说了环境变量的名字
          assertThat(context.getStartupFailure())
              .hasRootCauseInstanceOf(IllegalStateException.class)
              .hasStackTraceContaining("FIELD_ENCRYPTION_KEY");
        });
  }

  /** 用给定的密钥、版本和既往密钥构造实现（测试密钥都是公开假值）。 */
  private static AesGcmFieldCipher cipherFor(
      String key, int keyVersion, Map<Integer, String> previousKeys) {
    return new AesGcmFieldCipher(new FieldEncryptionProperties(key, keyVersion, previousKeys));
  }

  /** 把列值的第 {@code segmentIndex} 段（0 起）改掉一个字节，造“被改过”的密文。 */
  private static String tamperSegment(String stored, int segmentIndex) {
    String[] segments = stored.split(":", -1);
    byte[] bytes = Base64.getDecoder().decode(segments[segmentIndex]);
    bytes[0] = (byte) (bytes[0] ^ 0x01);
    segments[segmentIndex] = Base64.getEncoder().encodeToString(bytes);
    return String.join(":", segments);
  }
}
