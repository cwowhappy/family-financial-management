package io.github.cwowhappy.familyfinance.family.domain.service;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * 邀请码的生成和规范化（设计 1.2 节、2.2 节末段；决策 12）：8 位，数字和大写字母，不含 0、O、1、I—— 用户抄写和辨认时不混淆，码的空间约 1.1 万亿、 {@code
 * SecureRandom} 生成不可猜测（数据模型 3.5 节）。 全局的唯一由应用服务生成前查重、数据库的 {@code ux_invitations_code} 兜底。
 *
 * <p>规范化（去首尾空白、转大写、去掉中间的连字符和空格）和格式核对是静态方法： check、accept 读请求的地方都要用，规范化的唯一一处在这里。 生成是实例方法（随机源在实例里），在
 * {@code config/DomainConfig} 装配成 bean（领域层不加 Spring 的注解，代码规范 3.3）。 实例线程安全。
 */
public class InvitationCodeGenerator {

  /** 生成和核对共用的字符集：数字 2 到 9 加大写字母去掉 I、O，共 32 个（FS-ACC-04 输入字段）。 */
  public static final String CODE_CHARACTERS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  /** 邀请码的长度：8 位。 */
  public static final int CODE_LENGTH = 8;

  /** 随机数：共享一份（{@code SecureRandom} 线程安全）。 */
  private static final SecureRandom RANDOM = new SecureRandom();

  /**
   * 生成一个 8 位的邀请码：字符集里逐位取（决策 12：不可猜测）。 全局唯一不在这里保证——应用服务生成前查重（{@code
   * FamilyRepository.invitationCodeExists}）。
   */
  public String next() {
    StringBuilder code = new StringBuilder(CODE_LENGTH);
    for (int i = 0; i < CODE_LENGTH; i++) {
      code.append(CODE_CHARACTERS.charAt(RANDOM.nextInt(CODE_CHARACTERS.length())));
    }
    return code.toString();
  }

  /**
   * 规范化（设计 2.2 节末段）：去掉首尾空白、转成大写、去掉中间的连字符和空格—— 邀请链接把码按 4 位一组写（{@code ABCD-EFGH}），用户抄写时也可能带空格。
   * 只管形状，格式合不合规是 {@link #hasValidFormat} 的事。 转大写用 {@code Locale.ROOT}：默认的区域设置在别的语言下（土耳其语等）小写字母的大写不是
   * {@code ASCII} 的那个，规范化的结果会跟着机器的区域设置变。
   */
  public static String normalize(String raw) {
    if (raw == null) {
      return "";
    }
    return raw.trim().toUpperCase(Locale.ROOT).replace("-", "").replace(" ", "");
  }

  /**
   * 规范化之后的格式核对：8 位、每一位都在 2 到 9、A 到 Z 里且不是 I、O。 不合格（含 {@code 0}、{@code 1}、{@code I}、{@code O}
   * 或别的任何字符）按 {@code ACC_INVITATION_INVALID} 处理，由调用方抛。
   */
  public static boolean hasValidFormat(String normalized) {
    if (normalized == null || normalized.length() != CODE_LENGTH) {
      return false;
    }
    for (int i = 0; i < normalized.length(); i++) {
      if (CODE_CHARACTERS.indexOf(normalized.charAt(i)) < 0) {
        return false;
      }
    }
    return true;
  }
}
