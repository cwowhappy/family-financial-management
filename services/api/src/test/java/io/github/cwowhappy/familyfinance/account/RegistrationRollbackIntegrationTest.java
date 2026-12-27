package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategorySetupService;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.net.http.HttpResponse;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

/**
 * 注册进行到一半失败的回滚（ACC-I57，BR-09）：复制预置分类出问题时，用户、会话、账本和分类一个都不留。
 *
 * <p>这一条单独放一个类：替身换掉 {@code CategorySetupService} 之后，同一个上下文里“注册成功要留下 53 行分类”的用例就不再成立， 所以不和 {@code
 * RegistrationIntegrationTest} 共用上下文。
 */
@IntegrationTest
class RegistrationRollbackIntegrationTest extends AbstractIntegrationTest {

  private static final String INVITE_CODE = "test-invite";

  private static final String PASSWORD = "correct-horse-9";

  @Value("${local.server.port}")
  private int port;

  @MockitoBean private CategorySetupService categorySetupService;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  @BeforeEach
  void setUpRequests() {
    requests = new TestRequests(port, objectMapper);
  }

  @Test
  @DisplayName("复制预置分类失败时注册整体回滚：500 且正文没有内部细节，四张表里都没有这个用户（ACC-I57）")
  void failedRegistrationLeavesNothingBehind() throws Exception {
    doThrow(new IllegalStateException("复制预置分类失败"))
        .when(categorySetupService)
        .copyPresetCategories(any(), any());
    String username = "rollback" + TestNames.randomSuffix();
    Map<String, Object> body =
        Map.of("inviteCode", INVITE_CODE, "username", username, "password", PASSWORD);
    int categoriesBefore = categoryCount();

    HttpResponse<String> response =
        requests.postJson(
            TestClients.clientIp(), "/api/v1/auth/register", objectMapper.writeValueAsString(body));

    // 500、INTERNAL_ERROR，正文没有内部的细节（接口设计 5.2 节）
    assertThat(response.statusCode()).isEqualTo(500);
    ErrorResponseAssert error = new ErrorResponseAssert(response, objectMapper);
    assertThat(error.code()).isEqualTo("INTERNAL_ERROR");
    assertThat(error.message()).isEqualTo("服务端出了问题，请稍后再试");
    assertThat(error.details()).isEqualTo("[]");
    // 整体回滚：这个用户的行一张表里都没有（users、sessions、ledgers、categories）
    assertThat(userCount(username)).isZero();
    assertThat(relatedCount("sessions", username)).isZero();
    assertThat(relatedCount("ledgers", username)).isZero();
    assertThat(categoryCount()).isEqualTo(categoriesBefore);
  }

  /** 某个用户名的用户行数。 */
  private int userCount(String username) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE username = ?", Integer.class, username);
    return count == null ? 0 : count;
  }

  /** 某张表里跟这个用户名相关的行数（用户行不存在，引用它的行也不该有）。 */
  private int relatedCount(String table, String username) {
    String sql =
        "sessions".equals(table)
            ? "SELECT count(*) FROM sessions s JOIN users u ON u.id = s.user_id WHERE u.username = ?"
            : "SELECT count(*) FROM ledgers l JOIN users u ON u.id = l.owner_user_id WHERE u.username = ?";
    Integer count = jdbcTemplate.queryForObject(sql, Integer.class, username);
    return count == null ? 0 : count;
  }

  /** categories 表的总行数。 */
  private int categoryCount() {
    Integer categories =
        jdbcTemplate.queryForObject("SELECT count(*) FROM categories", Integer.class);
    return categories == null ? 0 : categories;
  }
}
