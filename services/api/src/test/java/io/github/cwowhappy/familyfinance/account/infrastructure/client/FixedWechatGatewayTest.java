package io.github.cwowhappy.familyfinance.account.infrastructure.client;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.application.WechatProperties;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 微信的替身网关：授权地址回到本站回调、测试授权码和 openid 的派生规则（决策 08，设计 1.4、5.3 节）。 用例是 BND-U06，见 test-cases/绑定与解绑.md 第 1
 * 章。
 */
class FixedWechatGatewayTest {

  private static FixedWechatGateway gateway() {
    return new FixedWechatGateway(new WechatProperties("fixed", "", "", "http://localhost:3000"));
  }

  @Test
  @DisplayName("授权地址是本站回调加 code=test-<state>&state=<state>（BND-U06）")
  void authorizationUrlRedirectsBackToTheLocalCallback() {
    // BND-U06（需求第 22 条；决策 08；设计 1.4 节）：替身的授权地址直接回到本站的回调，
    // 参数经 URLEncoder 编码（base64url 的 state 本身不含保留字符，编码后不变）
    String url = gateway().authorizationUrl("state-abc");

    assertThat(url)
        .isEqualTo(
            "http://localhost:3000/api/v1/auth/wechat/callback?code=test-state-abc&state=state-abc");
  }

  @Test
  @DisplayName("同一个 code 两次 exchangeOpenid 返回同一个 openid：派生规则恒定（BND-U06）")
  void sameCodeAlwaysDerivesTheSameOpenid() {
    // BND-U06：openid = "wechat-test-" + SHA-256(code) 的前 16 位十六进制——同一个 code 恒返回同一个 openid，
    // BND-I15 造“微信已被其它账号使用”（乙的 state 配甲用过的 code）靠的就是这条恒等
    Optional<String> first = gateway().exchangeOpenid("test-state-abc");
    Optional<String> second = gateway().exchangeOpenid("test-state-abc");

    assertThat(first).isPresent();
    assertThat(second).isEqualTo(first);
    // 前 16 位十六进制（SHA-256 截断），前缀 wechat-test-
    assertThat(first.orElseThrow())
        .startsWith("wechat-test-")
        .matches("^wechat-test-[0-9a-f]{16}$");
  }

  @Test
  @DisplayName("不同 state 得到不同 code、不同 openid：两个账号各发起授权就各绑各的（BND-U06）")
  void differentStatesYieldDifferentCodesAndOpenids() {
    // BND-U06：每次发起授权 state 不同 → code 不同 → openid 不同
    String first = gateway().exchangeOpenid("test-state-abc").orElseThrow();
    String second = gateway().exchangeOpenid("test-state-xyz").orElseThrow();

    assertThat(first).isNotEqualTo(second);
  }

  @Test
  @DisplayName("不是 test- 开头的 code 换不到 openid：替身只认自己的测试授权码")
  void foreignCodeYieldsEmpty() {
    // BND-I14 的④（code 无效）在网关层的形状：不是 test- 开头的 code 返回 empty
    assertThat(gateway().exchangeOpenid("invalid-code")).isEmpty();
    assertThat(gateway().exchangeOpenid("")).isEmpty();
    // code == null 那半条分支（修复轮，控制者从覆盖率报告点名）：回调缺参的形状在网关层也不换
    assertThat(gateway().exchangeOpenid(null)).isEmpty();
  }
}
