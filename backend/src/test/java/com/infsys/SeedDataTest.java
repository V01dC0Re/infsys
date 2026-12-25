package com.infsys;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Демо-данные из db/seed.sql.
 *
 * <p>Скрипт наполнения никем не проверялся до запуска руками: ошибка в нём
 * вылезает только при `./run.sh seed`. Здесь поднимается чистая схема V1–V7
 * в отдельной схеме БД, применяются db/reset.sql и db/seed.sql, а затем
 * проверяются счётчики и согласованность с моделью наследования:
 * снимки у пройденных, отсутствие фиктивных переопределений, плотные позиции.
 */
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
class SeedDataTest {
    private static final String URL = System.getenv("PERSISTENCE_TEST_DB_URL");
    private static final String USER = System.getenv().getOrDefault("PERSISTENCE_TEST_DB_USERNAME", "infsys");
    private static final String PASSWORD = System.getenv().getOrDefault("PERSISTENCE_TEST_DB_PASSWORD", "infsys");
    private static final String LOCATIONS = "classpath:db/migration";

    private final String schema = "seed_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

    @BeforeEach
    void migrateAndSeed() throws SQLException, IOException {
        Flyway.configure()
                .dataSource(URL, USER, PASSWORD)
                .schemas(schema)
                .defaultSchema(schema)
                .locations(LOCATIONS)
                .load()
                .migrate();
        apply("db/reset.sql");
        apply("db/seed.sql");
    }

    @AfterEach
    void dropSchema() throws SQLException {
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("drop schema if exists " + schema + " cascade");
        }
    }

    @Test
    void seedFillsSchemaWithConsistentInheritanceData() throws SQLException, IOException {
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);

            assertThat(scalar(statement, "select count(*) from user_accounts")).isEqualTo(1);
            assertThat(scalar(statement, "select count(*) from student_profiles")).isEqualTo(8);
            assertThat(scalar(statement, "select count(*) from course_templates")).isEqualTo(4);
            assertThat(scalar(statement, "select count(*) from template_lessons")).isEqualTo(14);
            assertThat(scalar(statement, "select count(*) from template_lessons where archived")).isEqualTo(2);
            assertThat(scalar(statement, "select count(*) from student_courses")).isEqualTo(10);
            assertThat(scalar(statement, "select count(*) from student_lessons")).isEqualTo(30);
            assertThat(scalar(statement, "select count(*) from lessons")).isEqualTo(17);
            assertThat(scalar(statement, "select count(*) from recurring_rules")).isEqualTo(1);
            assertThat(scalar(statement, "select count(*) from hidden_template_lessons")).isEqualTo(1);
            assertThat(scalar(statement, "select count(*) from materials")).isEqualTo(4);
            try (var rows = statement.executeQuery("select storage_key, size_bytes from materials")) {
                while (rows.next()) {
                    var file = repoPath("db/materials/" + rows.getString("storage_key"));
                    assertThat(file).isRegularFile();
                    assertThat(Files.size(file)).isEqualTo(rows.getLong("size_bytes"));
                }
            }

            // Пройденный урок заморожен: снимок заполнен, оверлей пуст (§4.7).
            assertThat(scalar(statement, """
                    select count(*) from student_lessons
                     where state = 'DONE'
                       and (snapshot_title is null or override_title is not null
                            or override_description is not null)
                    """)).isZero();
            assertThat(scalar(statement, "select count(*) from student_lessons where state = 'DONE'"))
                    .isGreaterThanOrEqualTo(5);

            // У связанного запланированного урока нет фиктивных переопределений (§6.3):
            // если поле записано в оверлей, оно обязано отличаться от шаблона,
            // иначе правки шаблона до ученика больше не доедут.
            assertThat(scalar(statement, """
                    select count(*) from student_lessons sl
                      join template_lessons tl on tl.id = sl.template_lesson_id
                     where sl.state = 'PLANNED'
                       and (sl.override_title = tl.title
                            or sl.override_description = tl.description)
                    """)).isZero();

            // При этом переопределения в наборе есть — иначе проверка выше пустая.
            assertThat(scalar(statement, """
                    select count(*) from student_lessons
                     where state = 'PLANNED'
                       and (override_title is not null or override_description is not null)
                    """)).isGreaterThanOrEqualTo(5);

            // Свои уроки и свои курсы держат контент в оверлее (CHECK-ограничения).
            assertThat(scalar(statement, """
                    select count(*) from student_lessons
                     where template_lesson_id is null and state = 'PLANNED' and override_title is null
                    """)).isZero();
            assertThat(scalar(statement, """
                    select count(*) from student_courses
                     where template_id is null and override_title is null
                    """)).isZero();

            // Позиции уроков курса и шаблона плотные, lesson_position только 0/1.
            assertThat(scalar(statement, """
                    select count(*) from (
                        select course_id
                          from student_lessons
                         group by course_id
                        having min(position) <> 0 or max(position) <> count(*) - 1
                    ) gaps
                    """)).isZero();
            assertThat(scalar(statement, """
                    select count(*) from (
                        select template_id
                          from template_lessons
                         group by template_id
                        having min(position) <> 0 or max(position) <> count(*) - 1
                    ) gaps
                    """)).isZero();
            assertThat(scalar(statement, """
                    select count(*) from student_lessons where lesson_position not in (0, 1)
                    """)).isZero();

            // Есть спаренное занятие: два урока курса на одном занятии.
            assertThat(scalar(statement, """
                    select count(*) from (
                        select lesson_id
                          from student_lessons
                         where lesson_id is not null
                         group by lesson_id
                        having count(*) = 2
                    ) pairs
                    """)).isGreaterThanOrEqualTo(1);

            // Архивный урок шаблона остался у ученика и помечен как удалённый (§4.8).
            assertThat(scalar(statement, """
                    select count(*) from student_lessons sl
                      join template_lessons tl on tl.id = sl.template_lesson_id
                     where tl.archived
                    """)).isGreaterThanOrEqualTo(1);

            // V7 удалил длительность урока, приоритет, бейдж и ссылку на доску:
            // seed не должен ссылаться на исчезнувшие колонки.
            assertThat(scalar(statement, """
                    select count(*) from information_schema.columns
                     where table_schema = '%s'
                       and (   (table_name = 'template_lessons'
                                and column_name in ('duration_minutes', 'content_updated_at'))
                            or (table_name = 'student_lessons'
                                and column_name in ('priority', 'override_duration_minutes',
                                                    'snapshot_duration_minutes', 'last_viewed_at'))
                            or (table_name = 'student_profiles' and column_name = 'board_url'))
                    """.formatted(schema))).isZero();

            // Seed не должен протаскивать jsonb-контент.
            assertThat(scalar(statement, """
                    select count(*) from information_schema.columns
                     where table_schema = '%s' and data_type = 'jsonb'
                    """.formatted(schema))).isZero();
        }
    }

    @Test
    void seedRefusesToRunOnNonEmptyDatabase() throws SQLException, IOException {
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            assertThat(scalar(statement, "select count(*) from student_profiles")).isEqualTo(8);
        }
        var failure = org.assertj.core.api.Assertions.catchThrowable(() -> apply("db/seed.sql"));
        assertThat(failure).hasMessageContaining("В базе уже есть данные");
    }

    private static Path repoPath(String resource) {
        var path = Path.of(resource);
        // Maven запускает тесты из backend/.
        return Files.exists(path) ? path : Path.of("..").resolve(resource);
    }

    private void apply(String resource) throws IOException, SQLException {
        var sql = Files.readString(repoPath(resource), StandardCharsets.UTF_8);
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            statement.execute("set client_min_messages to warning");
            // PostgreSQL JDBC выполняет весь скрипт одним simple-query вызовом.
            statement.execute(sql);
        }
    }

    private static long scalar(Statement statement, String sql) throws SQLException {
        try (ResultSet rs = statement.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            return rs.getLong(1);
        }
    }
}
