package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import io.github.cwowhappy.familyfinance.account.application.WechatProperties;
import io.github.cwowhappy.familyfinance.account.domain.WechatGateway;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 微信的替身网关（决策 08，设计 1.4、5.3 节）：授权地址直接回到本站的回调，带上按 {@code state} 派生的测试授权码 {@code
 * test-<state>}——每次发起授权得到不同的 code、不同的 openid，两个账号各发起各的授权就各绑各的。
 *
 * <p>{@code exchangeOpenid} 对 {@code test-} 开头的 code 返回 {@code "wechat-test-" + SHA-256(code) 的前 16
 * 位十六进制}：同一个 code 恒返回同一个 openid（派生规则恒定，“这个微信已被其它账号使用”的集成用例靠它——账号 B 的 state 配账号 A 用过的 code），不是
 * {@code test-} 开头的 code 换不到（BND-I14 的④）。它不访问任何外部地址、无状态。
 */
public class FixedWechatGateway implements WechatGateway {

  /** 测试授权码的前缀（只认它开头的 code）。 */
  public static final String TEST_CODE_PREFIX = "test-";

  /** 派生出的 openid 的前缀。 */
  private static final String OPENID_PREFIX = "wechat-test-";

  /** openid 取散列的前多少位十六进制。 */
  private static final int OPENID_HEX_LENGTH = 16;

  /** 授权回调的路径（和真实网关的 redirect_uri 同一条路径）。 */
  private static final String CALLBACK_PATH = "/api/v1/auth/wechat/callback";

  private final WechatProperties properties;

  public FixedWechatGateway(WechatProperties properties) {
    this.properties = properties;
  }

  @Override
  public String authorizationUrl(String state) {
    String code = TEST_CODE_PREFIX + state;
    return properties.publicBaseUrl()
        + CALLBACK_PATH
        + "?code="
        + URLEncoder.encode(code, StandardCharsets.UTF_8)
        + "&state="
        + URLEncoder.encode(state, StandardCharsets.UTF_8);
  }

  @Override
  public Optional<String> exchangeOpenid(String code) {
    if (code == null || !code.startsWith(TEST_CODE_PREFIX)) {
      return Optional.empty();
    }
    return Optional.of(OPENID_PREFIX + sha256Hex(code).substring(0, OPENID_HEX_LENGTH));
  }

  /** code 的 SHA-256，小写十六进制（64 个字符）。 */
  private static String sha256Hex(String code) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 在每个 Java 平台上都存在", e);
    }
  }
}
