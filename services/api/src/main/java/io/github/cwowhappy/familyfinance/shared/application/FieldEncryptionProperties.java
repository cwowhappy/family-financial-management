package io.github.cwowhappy.familyfinance.shared.application;

import jakarta.validation.constraints.NotBlank;
import java.util.Base64;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * 字段加密的配置（设计 1.3、5.2 节）：{@code app.security.field-encryption} 的主密钥、密钥版本和既往密钥。
 *
 * <p>{@code key}、{@code keyVersion} 经 application.yml 的占位符从环境变量 {@code FIELD_ENCRYPTION_KEY}、{@code
 * FIELD_ENCRYPTION_KEY_VERSION} 进来（这两个名字不是属性名的宽松形式，宽松绑定绑不上）。主密钥解不开或不是 32 字节时构造抛 {@link
 * IllegalStateException}——缺了或配错了要在启动时炸出来，不能等到第一条数据写坏（照 {@code RetentionProperties}
 * “缺了不校验就会出事”的同一逻辑）。
 *
 * @param key 主密钥：Base64 的 32 字节（{@code test} 配置下没有它服务起不来；{@code local} 有只用于本机的公开假值）
 * @param keyVersion 密钥的版本号，写进列值的第一段；没配时按 1 处理
 * @param previousKeys 既往版本的密钥（版本号 → Base64 密钥），轮换时旧版本的列靠它解；没配时按空映射处理
 */
@Validated
@ConfigurationProperties("app.security.field-encryption")
public record FieldEncryptionProperties(
    @NotBlank String key, Integer keyVersion, Map<Integer, String> previousKeys) {

  /** 主密钥的长度：AES-256 要恰好 32 字节。 */
  private static final int KEY_BYTES = 32;

  public FieldEncryptionProperties {
    byte[] keyBytes;
    try {
      keyBytes = key == null ? new byte[0] : Base64.getDecoder().decode(key);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("字段加密的主密钥不是合法的 Base64（环境变量 FIELD_ENCRYPTION_KEY）", e);
    }
    if (keyBytes.length != KEY_BYTES) {
      throw new IllegalStateException(
          "字段加密的主密钥解出来要恰好 %d 字节，实际 %d 字节（环境变量 FIELD_ENCRYPTION_KEY）"
              .formatted(KEY_BYTES, keyBytes.length));
    }
    keyVersion = keyVersion == null ? Integer.valueOf(1) : keyVersion;
    previousKeys = previousKeys == null ? Map.of() : Map.copyOf(previousKeys);
  }
}
