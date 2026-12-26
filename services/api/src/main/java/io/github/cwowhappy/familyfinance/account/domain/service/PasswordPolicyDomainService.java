package io.github.cwowhappy.familyfinance.account.domain.service;

import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordEqualsUsernameException;
import io.github.cwowhappy.familyfinance.account.domain.exception.PasswordWeakException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 口令规则的领域服务（FS-ACC-01 异常第 3 条；设计 1.2 节）：长度 8 到 64 个码点，不等于用户名（不分大小写），不在内置的常见弱口令清单里。
 *
 * <p>清单是 classpath 里的 {@code account/weak-passwords.txt}，来源和许可写在文件第一行，比较时两边都转成小写。领域层不依赖 Spring，由
 * config/DomainConfig 装配成 bean（全局约束的分层一节）。
 */
public class PasswordPolicyDomainService {

  /** 口令的最短长度，按码点数算（Q-36 默认处理第 2 条）。 */
  private static final int MIN_LENGTH = 8;

  /** 口令的最长长度，按码点数算。Bean Validation 的 @Size 数的是 UTF-16 单元，这里不靠它。 */
  private static final int MAX_LENGTH = 64;

  /** 内置的常见弱口令清单，已转小写。 */
  private final Set<String> weakPasswords;

  /** 从 classpath 读入内置的弱口令清单。 */
  public PasswordPolicyDomainService() {
    this.weakPasswords = loadWeakPasswords("/account/weak-passwords.txt");
  }

  /**
   * 校验口令，不满足规则时抛出对应的领域异常。
   *
   * <p>依次是长度（{@code VALIDATION_FAILED}，明细的字段是 {@code password}，设计 2.3 节）、和用户名相同、常见弱口令。用户名传 {@code
   * null} 表示这条规则不适用。
   */
  public void validate(String rawPassword, String username) {
    Objects.requireNonNull(rawPassword, "口令不能为空");
    int codePoints = rawPassword.codePointCount(0, rawPassword.length());
    if (codePoints < MIN_LENGTH || codePoints > MAX_LENGTH) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "密码必须是 8 到 64 个字符",
          List.of(new ErrorDetail("password", "SIZE", "密码必须是 8 到 64 个字符")));
    }
    if (username != null && rawPassword.equalsIgnoreCase(username)) {
      throw new PasswordEqualsUsernameException();
    }
    if (weakPasswords.contains(rawPassword.toLowerCase(Locale.ROOT))) {
      throw new PasswordWeakException();
    }
  }

  /** 读入清单：跳过第一行的来源说明（井号开头），统一转成小写。 */
  private static Set<String> loadWeakPasswords(String path) {
    var source =
        new InputStreamReader(
            Objects.requireNonNull(
                PasswordPolicyDomainService.class.getResourceAsStream(path), "弱口令清单缺失：" + path),
            StandardCharsets.UTF_8);
    try (BufferedReader reader = new BufferedReader(source)) {
      return reader
          .lines()
          .filter(line -> !line.startsWith("#"))
          .map(line -> line.toLowerCase(Locale.ROOT))
          .collect(Collectors.toUnmodifiableSet());
    } catch (IOException e) {
      throw new IllegalStateException("弱口令清单读取失败：" + path, e);
    }
  }
}
