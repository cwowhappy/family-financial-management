package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Argon2id 的散列适配器。用例是 ACC-U21（安全设计 3.3；设计 5.6 节），见 test-cases/账号安全.md。 */
class Argon2PasswordHashAdapterTest {

  @Test
  @DisplayName("同一个口令散列两次结果不同，都是 PHC 格式的 Argon2id，都能通过校验")
  void hashesWithRandomSaltAndPhcFormat() {
    // ACC-U21（安全设计 3.3）
    Argon2PasswordHashAdapter adapter = new Argon2PasswordHashAdapter(16, 32, 1, 256, 1);
    String first = adapter.hash("正确的口令八");
    String second = adapter.hash("正确的口令八");

    assertThat(first).isNotEqualTo(second);
    assertThat(first).startsWith("$argon2id$");
    assertThat(second).startsWith("$argon2id$");
    assertThat(adapter.matches("正确的口令八", first)).isTrue();
    assertThat(adapter.matches("正确的口令八", second)).isTrue();
    assertThat(adapter.matches("错误的口令八", first)).isFalse();
  }

  @Test
  @DisplayName("参数调高之后，旧的散列值照样能校验")
  void verifiesHashMadeWithOtherParameters() {
    // ACC-U21（设计 5.6 节：参数编码在散列值里，以后可以调高）
    Argon2PasswordHashAdapter low = new Argon2PasswordHashAdapter(16, 32, 1, 256, 1);
    String encoded = low.hash("正确的口令八");

    Argon2PasswordHashAdapter high = new Argon2PasswordHashAdapter(16, 32, 1, 1024, 3);
    assertThat(high.matches("正确的口令八", encoded)).isTrue();
    assertThat(high.matches("错误的口令八", encoded)).isFalse();
  }
}
