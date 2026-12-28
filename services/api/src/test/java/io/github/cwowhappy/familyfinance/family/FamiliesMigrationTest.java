package io.github.cwowhappy.familyfinance.family;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 家庭相关的迁移（{@code V0013} 建的 {@code families}、{@code family_memberships}、{@code invitations}、 {@code
 * member_profiles} 四张表）在空库上能全部执行。用例是 FAM-D01，见 test-cases/家庭.md。
 *
 * <p>列、索引、约束的逐列核对在 {@code SchemaMatchesDesignMigrationTest}（期望值照设计 3.2 节抄在测试资源里），
 * 这条用例只核对迁移真的跑过、表真的在。服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）。
 */
@IntegrationTest
class FamiliesMigrationTest extends AbstractIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 家庭相关的四张表（设计 3.2 节），建表的先后顺序。 */
  private static final List<String> FAMILY_TABLES =
      List.of("families", "family_memberships", "invitations", "member_profiles");

  @Test
  @DisplayName("迁移在空库上全部执行成功：正式目录的版本从 0001 起连续、没有空洞，四张家庭相关的表都在（FAM-D01）")
  void allMigrationsRanSuccessfullyAndFamilyTablesExist() throws IOException {
    // FAM-D01（设计 3.1、3.2 节）：迁移的条数按目录里的文件数核对，不写死（控制者的裁决：核对“正式目录的
    // 版本从 0001 起连续、没有空洞”——Task 2 时 0013 和 0015 之间的空洞是预期的，V0014 由 Task 4 补上，
    // 以后加迁移也不用再改这里）；flyway_schema_history 里还记着只在测试里用的迁移（db/migration/test 的
    // V9001），所以版本集合把两个目录的文件都算上
    PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
    Resource[] allMigrations = resolver.getResources("classpath*:db/migration/**/V*.sql");
    Resource[] officialMigrations = resolver.getResources("classpath*:db/migration/V*.sql");
    List<Integer> officialVersions = officialVersionNumbers(officialMigrations);
    List<Map<String, Object>> history =
        jdbcTemplate.queryForList(
            "SELECT version, success FROM flyway_schema_history ORDER BY installed_rank");

    assertThat(history).allSatisfy(row -> assertThat(row.get("success")).isEqualTo(Boolean.TRUE));
    assertThat(versionsInHistory(history)).isEqualTo(versionsOfMigrations(allMigrations));
    assertThat(officialVersions)
        .as("正式目录（db/migration）的版本从 0001 起连续、没有空洞")
        .isNotEmpty()
        .containsExactlyElementsOf(
            IntStream.rangeClosed(1, officialVersions.size()).boxed().toList());

    for (String table : FAMILY_TABLES) {
      Integer found =
          jdbcTemplate.queryForObject(
              "SELECT count(*) FROM information_schema.tables"
                  + " WHERE table_schema = current_schema() AND table_name = ?",
              Integer.class,
              table);
      assertThat(found).as("表 %s 应该在", table).isEqualTo(1);
    }
  }

  /** 目录里迁移文件名的版本（{@code V0013__create_families.sql} 的 {@code 0013}）。 */
  private static Set<String> versionsOfMigrations(Resource[] migrations) {
    return Arrays.stream(migrations)
        .map(Resource::getFilename)
        .map(name -> name.substring(1, name.indexOf('_')))
        .collect(Collectors.toSet());
  }

  /** 正式目录里迁移文件的版本号（{@code V0014__….sql} 的 14），升序。 */
  private static List<Integer> officialVersionNumbers(Resource[] migrations) {
    return Arrays.stream(migrations)
        .map(Resource::getFilename)
        .map(name -> Integer.valueOf(name.substring(1, name.indexOf('_'))))
        .sorted()
        .toList();
  }

  /** flyway_schema_history 里记录的版本。 */
  private static Set<String> versionsInHistory(List<Map<String, Object>> history) {
    return history.stream()
        .map(row -> String.valueOf(row.get("version")))
        .collect(Collectors.toSet());
  }
}
