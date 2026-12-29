package io.github.cwowhappy.familyfinance.shared.domain;

/**
 * 字段密文坏了时抛出：格式不对（不是“版本:初始向量:密文”三段、版本不是十进制数字、Base64 解不开）、认证失败（密文或初始向量被改、密钥不对）。
 *
 * <p>包装 JDK 的异常（{@code AEADBadTagException} 等），不把 JDK 的异常类型漏给调用方；不是业务规则违规，不挂错误码。
 */
public class FieldCryptoException extends RuntimeException {

  public FieldCryptoException(String message) {
    super(message);
  }

  public FieldCryptoException(String message, Throwable cause) {
    super(message, cause);
  }
}
