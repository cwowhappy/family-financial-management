package io.github.cwowhappy.familyfinance.schema;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 二十张业务表的结构和索引对照技术设计（F-001 design/README.md、F-002 design/README.md、F-003 design/README.md、F-004
 * design/README.md、F-005 design/README.md 和 F-006-account-security design/README.md）3.2 节。用例是
 * ACC-D11、 ACC-D12（数据库规范 6.1； 数据模型 3.7 第 1 条）、CAT-D01（F-003 的 {@code tags} 表，见
 * test-cases/分类与标签.md）、FAM-D01 的结构核对（F-004 的四张家庭相关的表，见 test-cases/家庭.md）、CUR-D01 的结构核对（F-005 的
 * {@code exchange_rates} 表，见 test-cases/币种与汇率.md）、BND-D01 的结构核对（F-006 的 {@code users} 五个新列，见
 * test-cases/绑定与解绑.md）、VC-D01 的结构核对（F-006 的 {@code verification_codes} 表，见 test-cases/手机号与验证码.md）和
 * BND-D02 的结构核对（F-006 的 {@code wechat_auth_states} 表，见 test-cases/绑定与解绑.md）。
 *
 * <p>期望值在测试资源里照设计 3.2 节逐列抄写（{@code expected-columns.csv}、{@code expected-indexes.csv}），
 * 独立于迁移和数据库的现状，互为核对。
 */
@IntegrationTest
class SchemaMatchesDesignMigrationTest extends AbstractIntegrationTest {

  /** 二十张业务表（设计 3.2 节），表名按迁移建表的顺序。 */
  private static final List<String> BUSINESS_TABLES =
      List.of(
          "users",
          "sessions",
          "audit_logs",
          "verification_codes",
          "wechat_auth_states",
          "currencies",
          "ledgers",
          "ledger_currencies",
          "ledger_selections",
          "category_templates",
          "categories",
          "accounts",
          "transactions",
          "idempotency_keys",
          "tags",
          "families",
          "family_memberships",
          "invitations",
          "member_profiles",
          "exchange_rates");

  /** 查询里二十张表名的清单，和 {@link #BUSINESS_TABLES} 一致。 */
  private static final String TABLE_LIST =
      "'users', 'sessions', 'audit_logs', 'verification_codes', 'wechat_auth_states', 'currencies',"
          + " 'ledgers',"
          + " 'ledger_currencies', 'ledger_selections', 'category_templates', 'categories',"
          + " 'accounts', 'transactions', 'idempotency_keys', 'tags', 'families',"
          + " 'family_memberships', 'invitations', 'member_profiles', 'exchange_rates'";

  /** 外键约束的名字：照设计 3.2 节的外键声明和数据库规范 2.4 的命名规则，ACC-D11 的核对对象。 */
  private static final Set<String> EXPECTED_FOREIGN_KEYS =
      Set.of(
          "fk_sessions_user_id",
          "fk_audit_logs_user_id",
          "fk_verification_codes_user_id",
          "fk_wechat_auth_states_user_id",
          "fk_ledgers_base_currency",
          "fk_ledgers_owner_user_id",
          "fk_ledgers_created_by",
          "fk_ledger_currencies_ledger_id",
          "fk_ledger_currencies_currency_code",
          "fk_ledger_selections_user_id",
          "fk_ledger_selections_ledger_id",
          "fk_categories_ledger_id",
          "fk_categories_created_by",
          "fk_categories_parent_id_ledger_id",
          "fk_categories_template",
          "fk_accounts_ledger_id",
          "fk_accounts_currency_code",
          "fk_accounts_created_by",
          "fk_transactions_ledger_id",
          "fk_transactions_currency_code",
          "fk_transactions_account_ledger",
          "fk_transactions_to_account_ledger",
          "fk_transactions_category_ledger",
          "fk_transactions_created_by",
          "fk_transactions_deleted_by",
          "fk_transactions_member_profile",
          "fk_transactions_to_currency_code",
          "fk_transactions_related",
          "fk_idempotency_keys_user_id",
          "fk_tags_ledger_id",
          "fk_tags_created_by",
          "fk_families_created_by",
          "fk_family_memberships_family_id",
          "fk_family_memberships_user_id",
          "fk_invitations_family_id",
          "fk_invitations_created_by",
          "fk_invitations_used_by",
          "fk_member_profiles_family_id",
          "fk_member_profiles_membership_id",
          "fk_member_profiles_created_by",
          "fk_ledgers_family_id",
          "fk_exchange_rates_source_currency",
          "fk_exchange_rates_target_currency");

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("每张表的列、类型、可空性和技术设计一致")
  void columnsMatchDesign() {
    // ACC-D12（数据模型 3.7 第 1 条；设计 3.2 节）；对 tags 表的核对是 CAT-D01（F-003 设计 3.2 节）；
    // 对家庭相关的四张表的核对是 FAM-D01（F-004 设计 3.2 节）；对汇率表的核对是 CUR-D01（F-005 设计 3.2 节）；
    // 对验证码表的核对是 VC-D01（F-006 设计 3.2 节）
    // 业务表恰好是这十九张：flyway_schema_history 不是业务表；sample_items 只在测试里用（db/migration/test 的 V9001）
    List<String> tables =
        jdbcTemplate.queryForList(
            "SELECT table_name FROM information_schema.tables"
                + " WHERE table_schema = current_schema() AND table_type = 'BASE TABLE'"
                + " AND table_name NOT IN ('flyway_schema_history', 'sample_items')",
            String.class);
    assertThat(tables).containsExactlyInAnyOrderElementsOf(BUSINESS_TABLES);

    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT table_name, column_name, udt_name, character_maximum_length,"
                + " numeric_precision, numeric_scale, is_nullable"
                + " FROM information_schema.columns WHERE table_schema = current_schema()"
                + " AND table_name IN ("
                + TABLE_LIST
                + ") ORDER BY table_name, ordinal_position");
    Map<String, List<String>> actual = groupActualColumns(rows);
    Map<String, List<String>> expected =
        readExpectedRows("expected-columns.csv", "table,column,type,nullable", 3);

    // 每张表的列逐行相等：列名、类型（变长的带长度）、可空性，顺序就是表里的列序
    for (String table : BUSINESS_TABLES) {
      assertThat(actual.get(table))
          .as("表 %s 的列和设计不一致", table)
          .containsExactlyElementsOf(expected.get(table));
    }
  }

  @Test
  @DisplayName("每张表的索引名字和技术设计一致")
  void indexesMatchDesign() {
    // ACC-D11（数据库规范 6.1；设计 3.2 节）：含主键自带的索引和两个带条件的唯一索引
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT tablename, indexname FROM pg_indexes WHERE schemaname = current_schema()"
                + " AND tablename IN ("
                + TABLE_LIST
                + ")");
    Map<String, Set<String>> actual = new HashMap<>();
    for (Map<String, Object> row : rows) {
      actual
          .computeIfAbsent(String.valueOf(row.get("tablename")), key -> new HashSet<>())
          .add(String.valueOf(row.get("indexname")));
    }
    Map<String, List<String>> expected = readExpectedRows("expected-indexes.csv", "table,index", 1);

    for (String table : BUSINESS_TABLES) {
      assertThat(actual.get(table))
          .as("表 %s 的索引和设计不一致", table)
          .containsExactlyInAnyOrderElementsOf(expected.get(table));
    }
  }

  @Test
  @DisplayName("每个外键列都有索引")
  void foreignKeyColumnsAreIndexed() {
    // ACC-D11（数据库规范 6.1 第 1 条）：外键的列要有索引，主键和唯一约束自带的索引算在内。
    // 外键照设计 3.2 节是这 43 个（V0018 给 transactions 加了 to_currency_code、related 两条，V0016 给 exchange_rates
    // 加了两条，V0019 给 categories 加了 template 一条，V0022 给 verification_codes 加了 user_id 一条，
    // V0024 给 wechat_auth_states 加了 user_id 一条）；
    // 每个外键的列要恰好是某个索引开头的几列（复合外键看前缀）
    List<Map<String, Object>> foreignKeys =
        jdbcTemplate.queryForList(
            "SELECT con.conrelid::regclass::text AS table_name, con.conname,"
                + " array_to_string(array_agg(att.attname ORDER BY k.ord), ',') AS columns"
                + " FROM pg_constraint con"
                + " CROSS JOIN LATERAL unnest(con.conkey) WITH ORDINALITY AS k(attnum, ord)"
                + " JOIN pg_attribute att ON att.attrelid = con.conrelid AND att.attnum = k.attnum"
                + " WHERE con.contype = 'f' AND con.conrelid::regclass::text IN ("
                + TABLE_LIST
                + ") GROUP BY con.conrelid, con.conname");
    assertThat(foreignKeys.stream().map(row -> String.valueOf(row.get("conname"))))
        .containsExactlyInAnyOrderElementsOf(EXPECTED_FOREIGN_KEYS);

    // 索引开头的列：表达式索引（带 COALESCE 的唯一索引）在这里取不到列，本来也当不了外键的索引
    List<Map<String, Object>> indexes =
        jdbcTemplate.queryForList(
            "SELECT idx.indrelid::regclass::text AS table_name,"
                + " array_to_string(array_agg(att.attname ORDER BY k.ord), ',') AS columns"
                + " FROM pg_index idx"
                + " CROSS JOIN LATERAL unnest(idx.indkey) WITH ORDINALITY AS k(attnum, ord)"
                + " JOIN pg_attribute att ON att.attrelid = idx.indrelid AND att.attnum = k.attnum"
                + " WHERE idx.indrelid::regclass::text IN ("
                + TABLE_LIST
                + ") GROUP BY idx.indrelid, idx.indexrelid");
    Set<String> indexPrefixes = new HashSet<>();
    for (Map<String, Object> index : indexes) {
      indexPrefixes.add(index.get("table_name") + ":" + index.get("columns"));
    }

    for (Map<String, Object> foreignKey : foreignKeys) {
      String prefix = foreignKey.get("table_name") + ":" + foreignKey.get("columns");
      assertThat(indexPrefixes)
          .as(
              "外键 %s.%s 的列(%s)没有以这些列开头的索引",
              foreignKey.get("table_name"), foreignKey.get("conname"), foreignKey.get("columns"))
          .anyMatch(candidate -> candidate.equals(prefix) || candidate.startsWith(prefix + ","));
    }
  }

  /** 数据库里的列按表归组：每行是“列名,类型,可空性”，类型转成 PostgreSQL 的名字（变长的带长度，数值的带精度）。 */
  private static Map<String, List<String>> groupActualColumns(List<Map<String, Object>> rows) {
    Map<String, List<String>> grouped = new TreeMap<>();
    for (Map<String, Object> row : rows) {
      grouped
          .computeIfAbsent(String.valueOf(row.get("table_name")), key -> new ArrayList<>())
          .add(
              row.get("column_name")
                  + ","
                  + columnType(
                      String.valueOf(row.get("udt_name")),
                      (Number) row.get("character_maximum_length"),
                      (Number) row.get("numeric_precision"),
                      (Number) row.get("numeric_scale"))
                  + ","
                  + row.get("is_nullable"));
    }
    return grouped;
  }

  /** information_schema 的内部类型名转成 PostgreSQL 的类型名（数据库规范第 4 章）。 */
  private static String columnType(String udtName, Number length, Number precision, Number scale) {
    return switch (udtName) {
      case "varchar" -> "varchar(" + length.intValue() + ")";
      case "bool" -> "boolean";
      case "int2" -> "smallint";
      case "int4" -> "integer";
      case "numeric" -> "numeric(" + precision.intValue() + "," + scale.intValue() + ")";
      default -> udtName;
    };
  }

  /**
   * 读入期望的行：井号开头是注释，跳过；第一行是表头（{@code expectedHeader}），先校验它的内容，不对就断言失败， 之后的行全部当数据。按表归组，保持文件里的行序。
   * 表名是第一列，键是其后 {@code keyColumns} 列并成的 “列名,类型,可空性”（columns）或索引名（indexes）。
   */
  private static Map<String, List<String>> readExpectedRows(
      String resource, String expectedHeader, int keyColumns) {
    var source =
        new InputStreamReader(
            Objects.requireNonNull(
                SchemaMatchesDesignMigrationTest.class.getResourceAsStream("/schema/" + resource),
                "期望的结构清单缺失：" + resource),
            StandardCharsets.UTF_8);
    try (BufferedReader reader = new BufferedReader(source)) {
      Map<String, List<String>> grouped = new TreeMap<>();
      List<String> lines =
          reader.lines().filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
      assertThat(lines)
          .as("期望清单 %s 的第一行要是表头 %s", resource, expectedHeader)
          .first()
          .isEqualTo(expectedHeader);
      lines.stream()
          .skip(1)
          .map(SchemaMatchesDesignMigrationTest::splitCsvLine)
          .forEach(fields -> {
            String table = fields.get(0);
            String key = String.join(",", fields.subList(1, 1 + keyColumns));
            grouped.computeIfAbsent(table, ignored -> new ArrayList<>()).add(key);
          });
      return grouped;
    } catch (IOException e) {
      throw new IllegalStateException("期望的结构清单读取失败：" + resource, e);
    }
  }

  /**
   * 按逗号切一行 CSV。双引号里的逗号是内容的一部分，不算分隔符：数值类型的精度写成 {@code "numeric(19,4)"}， 逗号不能拆开（{@code split}
   * 不认引号，这里自己解析）。
   */
  private static List<String> splitCsvLine(String line) {
    List<String> fields = new ArrayList<>();
    StringBuilder field = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < line.length(); i++) {
      char c = line.charAt(i);
      if (quoted) {
        if (c == '"') {
          if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
            field.append('"');
            i++;
          } else {
            quoted = false;
          }
        } else {
          field.append(c);
        }
      } else if (c == '"') {
        quoted = true;
      } else if (c == ',') {
        fields.add(field.toString());
        field.setLength(0);
      } else {
        field.append(c);
      }
    }
    fields.add(field.toString());
    return fields;
  }
}
