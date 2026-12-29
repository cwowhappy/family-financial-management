package io.github.cwowhappy.familyfinance.account.domain;

import java.util.Optional;

/** 微信开放平台网站应用授权的端口（T-19 的绑定微信）。 两个方法都是出网的调用，调用方放在事务外面。 */
public interface WechatGateway {

  /** 发起授权要跳转的地址（带上了回调地址和 state）。 */
  String authorizationUrl(String state);

  /** 用回调带来的 code 换用户的 openid；无效、已用过或外部服务不可用时返回 empty。 */
  Optional<String> exchangeOpenid(String code);
}
