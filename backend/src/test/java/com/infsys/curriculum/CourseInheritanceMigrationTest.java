package com.infsys.curriculum;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Перенос существующих данных миграцией V6.
 *
 * <p>Интеграционные тесты стартуют с пустой схемы, поэтому «данные переносятся
 * без потери» там не проверяется вовсе. Здесь миграция прогоняется на отдельной
 * схеме: сначала до V5, затем вставляются строки в форме до наследования,
 * затем применяется V6 — и проверяется, что ничего не потерялось и не появилось
 * лишних переопределений.
 */
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
class CourseInheritanceMigrationTest {
    private static final String URL = System.getenv("PERSISTENCE_TEST_DB_URL");
    private static final String USER = System.getenv().getOrDefault("PERSISTENCE_TEST_DB_USERNAME", "infsys");
    private static final String PASSWORD = System.getenv().getOrDefault("PERSISTENCE_TEST_DB_PASSWORD", "infsys");
    private static final String LOCATIONS = "classpath:db/migration";

    private final String schema = "mig_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

    @BeforeEach
    void migrateToV5() {
        flyway("5").migrate();
    }

    @AfterEach
    void dropSchema() throws SQLException {
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("drop schema if exists " + schema + " cascade");
        }
    }

    @Test
    void keepsOwnDescriptionWhenTitleMatchesAndWritesNoPhantomOverrides() throws SQLException {
        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD)) {
            connection.setAutoCommit(true);
            try (var statement = connection.createStatement()) {
                statement.execute("set search_path to " + schema);
                statement.execute("""
                        insert into user_accounts (email, password_hash) values ('mig@example.test', 'x')
                        """);
                statement.execute("insert into student_profiles (tutor_id, first_name) values (1, 'A')");
                statement.execute("""
                        insert into course_templates (tutor_id, title) values (1, 'Template')
                        """);
                statement.execute("""
                        insert into template_topics (template_id, position, title, description, duration_minutes)
                        values (1, 0, 'T1', null, 60),
                               (1, 1, 'T2', 'шаблонное описание', 60),
                               (1, 2, 'T3', 'шаблонное описание', 60),
                               (1, 3, 'T4', null, 60)
                        """);
                statement.execute("""
                        insert into study_plans (student_id, template_id, title) values (1, 1, 'Plan')
                        """);
                // Схема до наследования правила title и description независимо.
                statement.execute("""
                        insert into plan_items
                            (study_plan_id, source_topic_id, lesson_id, lesson_position, position,
                             title, description, priority, completed)
                        values (1, 1, null, 0, 0, 'T1', 'важная заметка преподавателя', 0, false),
                               (1, 2, null, 0, 1, 'T2', 'шаблонное описание', 0, false),
                               (1, 3, null, 0, 2, 'T3 исправлено', 'шаблонное описание', 0, false),
                               (1, 4, null, 0, 3, 'T4', null, 0, true),
                               (1, null, null, 0, 4, 'Свой', 'своё описание', 0, false)
                        """);
            }
        }

        flyway("6").migrate();

        try (Connection connection = DriverManager.getConnection(URL, USER, PASSWORD);
             Statement statement = connection.createStatement()) {
            statement.execute("set search_path to " + schema);
            assertThat(row(statement, 0))
                    // заголовок совпал с шаблоном — переопределения нет, но описание сохранено
                    .containsEntry("override_title", null)
                    .containsEntry("override_description", "важная заметка преподавателя");
            assertThat(row(statement, 1))
                    // оба поля совпали с шаблоном — ни одного фиктивного переопределения
                    .containsEntry("override_title", null)
                    .containsEntry("override_description", null);
            assertThat(row(statement, 2))
                    // заголовок отличается — переносится только он
                    .containsEntry("override_title", "T3 исправлено")
                    .containsEntry("override_description", null);
            assertThat(row(statement, 3))
                    // пройденный урок заморожен снимком, оверлей не пишется
                    .containsEntry("state", "DONE")
                    .containsEntry("override_title", null)
                    .containsEntry("snapshot_title", "T4");
            assertThat(row(statement, 4))
                    // свой урок хранит контент целиком в оверлее
                    .containsEntry("template_lesson_id", null)
                    .containsEntry("override_title", "Свой")
                    .containsEntry("override_description", "своё описание");
        }
    }

    private Flyway flyway(String target) {
        return Flyway.configure()
                .dataSource(URL, USER, PASSWORD)
                .schemas(schema)
                .defaultSchema(schema)
                .locations(LOCATIONS)
                .target(target)
                .load();
    }

    private static java.util.Map<String, Object> row(Statement statement, int position) throws SQLException {
        try (ResultSet rs = statement.executeQuery("""
                select template_lesson_id, state, override_title, override_description, snapshot_title
                  from student_lessons
                 where position = %d
                """.formatted(position))) {
            assertThat(rs.next()).isTrue();
            var result = new java.util.LinkedHashMap<String, Object>();
            result.put("template_lesson_id", rs.getObject("template_lesson_id"));
            result.put("state", rs.getString("state"));
            result.put("override_title", rs.getString("override_title"));
            result.put("override_description", rs.getString("override_description"));
            result.put("snapshot_title", rs.getString("snapshot_title"));
            return result;
        }
    }
}
