package io.github.cwowhappy.familyfinance.currency;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 币种清单的接口（{@code GET /api/v1/currencies}，F-005 设计 2.1 节）。 用例是 CUR-I01 到 CUR-I03（见
 * features/F-005-multi-currency/test-cases/币种与汇率.md 第 3 章）： CUR-I01、CUR-I02 里汇率查询接口的那一次在 {@code
 * LedgerExchangeRateEndpointsIntegrationTest}（两个接口各断言一次）。 币种清单是全局字典（不在账本路径下），只要登录、任何登录用户可读，无业务错误。
 */
@IntegrationTest
class CurrencyEndpointsIntegrationTest extends AbstractIntegrationTest {

  private static final String PATH_CURRENCIES = "/api/v1/currencies";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @Test
  @DisplayName("没有登录时币种清单是 401（CUR-I01，汇率查询接口的那一次在账本侧的测试类）")
  void currenciesRequireLogin() throws Exception {
    HttpResponse<String> response = http.get(PATH_CURRENCIES, null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，币种清单是 403、ACC_PASSWORD_CHANGE_REQUIRED（CUR-I02）")
  void mustChangePasswordBlocksCurrencies() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("curp" + suffix(), true);

    HttpResponse<String> response = http.get(PATH_CURRENCIES, account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("登录后读币种清单：31 项、按代码字典序（AUD 最前、ZAR 最后）、每项五个字段（CUR-I03）")
  void currenciesListIsTheDictionaryInCodeOrder() throws Exception {
    // CUR-I03（需求 8；设计 2.1 节）：全局字典，种子是 V0017 的 31 行；USD、JPY 的取值照用例
    TestAccounts.TestAccount account = testAccounts.create("curd" + suffix());

    HttpResponse<String> response = http.get(PATH_CURRENCIES, account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body = readMap(response);
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    assertThat(items).hasSize(31);
    assertThat(body.keySet()).containsExactly("items");
    assertThat(items.get(0).get("code")).isEqualTo("AUD");
    assertThat(items.get(items.size() - 1).get("code")).isEqualTo("ZAR");
    for (Map<String, Object> item : items) {
      assertThat(item.keySet())
          .containsExactly("code", "name", "numericCode", "decimals", "symbol");
    }
    Map<String, Object> usd = itemByCode(items, "USD");
    assertThat(usd.get("name")).isEqualTo("美元");
    assertThat(usd.get("numericCode")).isEqualTo("840");
    assertThat(usd.get("decimals")).isEqualTo(2);
    assertThat(usd.get("symbol")).isEqualTo("$");
    assertThat(itemByCode(items, "JPY").get("decimals")).isEqualTo(0);
    assertThat(itemByCode(items, "CNY")).isNotNull();
  }

  /** 清单里按代码找一项。 */
  private static Map<String, Object> itemByCode(List<Map<String, Object>> items, String code) {
    return items.stream()
        .filter(item -> code.equals(item.get("code")))
        .findFirst()
        .orElseThrow(() -> new AssertionError("清单里没有币种：" + code));
  }

  private Map<String, Object> readMap(HttpResponse<String> response) throws Exception {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }
}
