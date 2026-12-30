package io.github.cwowhappy.familyfinance.shared.infrastructure;

import io.github.cwowhappy.familyfinance.shared.application.FieldEncryptionProperties;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCryptoException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 字段加密的实现：AES-256-GCM 加盲索引（设计 1.3 节，决策 05）。
 *
 * <p>列格式是“版本:初始向量:密文”三段、各 Base64（版本是十进制数字）：版本来自配置的密钥版本号，解密按它选密钥——当前版本用当前密钥， 在 {@code previousKeys}
 * 里用那把，都不在抛 {@link IllegalStateException}（密钥丢失或配错是配置问题）。轮换的准备做在格式和查找上， 重新加密的任务不做（M1 单密钥）。每次加密用 12
 * 字节的随机初始向量、128 位认证标签——密钥和初始向量的组合不复用是 GCM 的硬要求， 随机初始向量天然满足。列值坏了（格式不对、认证失败）和篡改同等对待，一律抛 {@link
 * FieldCryptoException}，不返回任何近似原文。
 *
 * <p>盲索引键从主密钥派生：HMAC-SHA256(主密钥, "ffm-field-blind-index-v1")，不加新的环境变量；输出 64 个十六进制字符。
 */
public class AesGcmFieldCipher implements FieldCipher {

  /** 盲索引键的派生标签（决策 05）：不同用途的派生互不干扰。 */
  private static final String BLIND_INDEX_KEY_LABEL = "ffm-field-blind-index-v1";

  /** GCM 的初始向量：12 字节随机数。 */
  private static final int IV_BYTES = 12;

  /** GCM 的认证标签：128 位。 */
  private static final int TAG_BITS = 128;

  /** 列值的三段分隔符：Base64 的标准字母表里没有它，不会出现歧义。 */
  private static final String SEPARATOR = ":";

  private final int currentVersion;

  /** 版本号 → 密钥：含当前版本和 previousKeys 里的全部版本。 */
  private final Map<Integer, SecretKey> keysByVersion;

  private final byte[] blindIndexKey;

  private final SecureRandom random = new SecureRandom();

  public AesGcmFieldCipher(FieldEncryptionProperties properties) {
    this.currentVersion = properties.keyVersion();
    Map<Integer, SecretKey> keys = new HashMap<>();
    properties.previousKeys().forEach((version, key) -> keys.put(version, secretKeyOf(key)));
    keys.put(currentVersion, secretKeyOf(properties.key()));
    this.keysByVersion = Map.copyOf(keys);
    this.blindIndexKey = deriveBlindIndexKey(decodeKey(properties.key()));
  }

  @Override
  public String encrypt(String plaintext) {
    try {
      byte[] iv = new byte[IV_BYTES];
      random.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE,
          keysByVersion.get(currentVersion),
          new GCMParameterSpec(TAG_BITS, iv));
      byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      return currentVersion
          + SEPARATOR
          + Base64.getEncoder().encodeToString(iv)
          + SEPARATOR
          + Base64.getEncoder().encodeToString(ciphertext);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("字段加密失败：AES-256-GCM 在每个 Java 平台上都存在", e);
    }
  }

  @Override
  public String decrypt(String stored) {
    String[] segments = stored == null ? new String[0] : stored.split(SEPARATOR, -1);
    if (segments.length != 3) {
      throw new FieldCryptoException("字段密文的列值不是“版本:初始向量:密文”三段：只由本实现写入，读回来对不上格式就是被改过或坏了");
    }
    int version = parseVersion(segments[0]);
    SecretKey key = keysByVersion.get(version);
    if (key == null) {
      throw new IllegalStateException(
          "字段密文的版本 %d 不在配置里（当前版本 %d）：密钥丢失或配错".formatted(version, currentVersion));
    }
    byte[] iv = base64Segment(segments[1]);
    byte[] ciphertext = base64Segment(segments[2]);
    try {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      return StandardCharsets.UTF_8.decode(ByteBuffer.wrap(cipher.doFinal(ciphertext))).toString();
    } catch (AEADBadTagException e) {
      throw new FieldCryptoException("字段密文的认证失败：密文或初始向量被改过，或密钥不对", e);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      throw new FieldCryptoException("字段密文解不开：初始向量或密文坏了", e);
    }
  }

  @Override
  public String blindIndex(String normalized) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(blindIndexKey, "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(normalized.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HMAC-SHA256 在每个 Java 平台上都存在", e);
    }
  }

  /** 版本段：十进制数字。别的形式是格式坏了（列值只由本实现写入），和篡改同等对待。 */
  private static int parseVersion(String segment) {
    if (!segment.matches("\\d+")) {
      throw new FieldCryptoException("字段密文的版本段不是十进制数字：列值被改过或坏了");
    }
    try {
      return Integer.parseInt(segment);
    } catch (NumberFormatException e) {
      throw new FieldCryptoException("字段密文的版本段超出可表示的范围：列值被改过或坏了", e);
    }
  }

  /** 初始向量和密文段：各是 Base64。解不开说明列值被改过或坏了。 */
  private static byte[] base64Segment(String segment) {
    try {
      return Base64.getDecoder().decode(segment);
    } catch (IllegalArgumentException e) {
      throw new FieldCryptoException("字段密文的段不是合法的 Base64：列值被改过或坏了", e);
    }
  }

  /** 解出一把密钥：Base64 的 32 字节，不对是配置问题，启动时炸出来。 */
  private static SecretKey secretKeyOf(String base64Key) {
    return new SecretKeySpec(decodeKey(base64Key), "AES");
  }

  private static byte[] decodeKey(String base64Key) {
    byte[] bytes;
    try {
      bytes = Base64.getDecoder().decode(base64Key);
    } catch (IllegalArgumentException e) {
      throw new IllegalStateException("字段加密的密钥不是合法的 Base64", e);
    }
    if (bytes.length != 32) {
      throw new IllegalStateException("字段加密的密钥解出来要恰好 32 字节，实际 %d 字节".formatted(bytes.length));
    }
    return bytes;
  }

  /** 盲索引键：HMAC-SHA256(主密钥字节, 固定标签)（决策 05）——不加新的环境变量。 */
  private static byte[] deriveBlindIndexKey(byte[] masterKey) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(masterKey, "HmacSHA256"));
      return mac.doFinal(BLIND_INDEX_KEY_LABEL.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HMAC-SHA256 在每个 Java 平台上都存在", e);
    }
  }
}
