package io.github.cwowhappy.familyfinance.account.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.application.SentSmsCodes;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * 测试取码接口只按 {@code app.sms.provider} 的取值装配。用例是 VC-U08（补充说明第 11 条；决策 08；设计 2.4 节），见
 * test-cases/手机号与验证码.md。不起完整上下文，只装配控制器和替身端口的一个假实现。
 */
class TestSmsControllerTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withUserConfiguration(TestSmsController.class)
          .withBean(SentSmsCodes.class, () -> e164 -> Optional.empty());

  @Test
  @DisplayName("app.sms.provider=fixed 时取码接口的控制器 bean 存在（VC-U08）")
  void controllerIsRegisteredUnderFixedProvider() {
    // VC-U08（决策 08；设计 2.4 节）：替身装配时它就在生产代码里，端到端要靠它取码
    runner
        .withPropertyValues("app.sms.provider=fixed")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).hasSingleBean(TestSmsController.class);
        });
  }

  @Test
  @DisplayName("app.sms.provider=aliyun 时不注册（真实环境暴露不了验证码，路径 404）（VC-U08）")
  void controllerIsAbsentUnderAliyunProvider() {
    // VC-U08：@ConditionalOnProperty 只认 fixed，别的取值下这个控制器类不注册
    runner
        .withPropertyValues("app.sms.provider=aliyun")
        .run(context -> {
          assertThat(context).hasNotFailed();
          assertThat(context).doesNotHaveBean(TestSmsController.class);
        });
  }
}
