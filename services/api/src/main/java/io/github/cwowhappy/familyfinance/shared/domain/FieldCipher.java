package io.github.cwowhappy.familyfinance.shared.domain;

/** 字段加密的端口：AES-256-GCM 的加解密和盲索引（安全设计第 6 章）。实现有状态，在基础设施层。 */
public interface FieldCipher {

  /** 明文加密成“版本:初始向量:密文”三段（各 Base64，版本是十进制数字）。 */
  String encrypt(String plaintext);

  /**
   * 按列里存的版本选密钥解密；版本不在配置里时抛 {@link IllegalStateException}（密钥丢失或配错，是配置问题，不是数据问题）。
   *
   * <p>列值坏了（格式不对、认证失败——密文或初始向量被改、密钥不对）一律抛 {@link FieldCryptoException}（包装 JDK 的异常），不把 JDK
   * 的异常类型漏给调用方。
   */
  String decrypt(String stored);

  /** 规范化之后的值的盲索引：HMAC-SHA256 的十六进制串。同一个值恒得同一个串，才能按值查找。 */
  String blindIndex(String normalized);
}
