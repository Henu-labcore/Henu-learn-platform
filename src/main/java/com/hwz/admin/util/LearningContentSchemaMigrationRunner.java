package com.hwz.admin.util;

import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

@Component
public class LearningContentSchemaMigrationRunner implements CommandLineRunner {

    private final JdbcTemplate jdbcTemplate;

    public LearningContentSchemaMigrationRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        ensureColumn("learning_item", "status",
                "ALTER TABLE learning_item ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PUBLISHED' AFTER features");
        ensureColumn("learning_item", "template_path",
                "ALTER TABLE learning_item ADD COLUMN template_path VARCHAR(255) NULL AFTER status");
        ensureColumn("learning_item", "author_id",
                "ALTER TABLE learning_item ADD COLUMN author_id BIGINT NULL AFTER template_path");
        ensureColumn("learning_item", "published_at",
                "ALTER TABLE learning_item ADD COLUMN published_at DATETIME NULL AFTER author_id");
        ensureColumn("learning_item", "created_at",
                "ALTER TABLE learning_item ADD COLUMN created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP AFTER published_at");
        ensureColumn("learning_item", "updated_at",
                "ALTER TABLE learning_item ADD COLUMN updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP AFTER created_at");

        jdbcTemplate.update("UPDATE learning_item SET status = 'PUBLISHED' WHERE status IS NULL OR status = ''");
        ResourceDatabasePopulator exercises = new ResourceDatabasePopulator(new ClassPathResource("db/learning_exercise.sql"));
        exercises.setSqlScriptEncoding("UTF-8");
        exercises.execute(jdbcTemplate.getDataSource());
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS learning_exercise_attempt ("
                + "attempt_id CHAR(36) NOT NULL PRIMARY KEY, user_id BIGINT NOT NULL, item_pk BIGINT NOT NULL, "
                + "passed_cases INT NOT NULL, total_cases INT NOT NULL, created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6), "
                + "INDEX idx_exercise_attempt_user_item (user_id, item_pk, created_at)) "
                + "ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ensureColumn("learning_exercise_attempt", "graded",
                "ALTER TABLE learning_exercise_attempt ADD COLUMN graded BOOLEAN NOT NULL DEFAULT TRUE");
        ensureColumn("learning_exercise_attempt", "case_results",
                "ALTER TABLE learning_exercise_attempt ADD COLUMN case_results JSON NULL");
        ensureColumn("learning_exercise", "additional_cases",
                "ALTER TABLE learning_exercise ADD COLUMN additional_cases JSON NULL");
        jdbcTemplate.update("UPDATE learning_exercise e JOIN learning_item i ON i.item_pk = e.item_pk "
                + "SET e.additional_cases = JSON_ARRAY(JSON_OBJECT('input', CONCAT('ABC', CHAR(10 USING utf8mb4), '0'), 'output', 'ABC'), "
                + "JSON_OBJECT('input', CONCAT('ABC', CHAR(10 USING utf8mb4), '-1'), 'output', 'ZAB')) "
                + "WHERE i.json_id = 834729 AND i.title LIKE '凯撒密码%' AND e.additional_cases IS NULL AND e.requirements = ?",
                "从标准输入读取一个大写英文字母串，再读取一个整数位移量。对每个字母执行凯撒位移，超过 Z 时循环回 A。输出转换后的字符串。");
        jdbcTemplate.update("UPDATE learning_exercise e JOIN learning_item i ON i.item_pk = e.item_pk "
                + "SET e.additional_cases = JSON_ARRAY(JSON_OBJECT('input', CONCAT('XYZ', CHAR(10 USING utf8mb4), '1 3'), 'output', 'ABC'), "
                + "JSON_OBJECT('input', CONCAT('HELLO', CHAR(10 USING utf8mb4), '1 0'), 'output', 'HELLO')) "
                + "WHERE i.json_id = 873492 AND i.title LIKE '仿射密码%' AND e.additional_cases IS NULL AND e.requirements = ?",
                "从标准输入读取一个大写英文字母串，再读取同一行的整数 a 和 b。令 A 对应 0，按 (a*x+b) mod 26 转换每个字母，输出转换后的字符串。");
        // Repair only the original seed values. Preserve teacher-edited cases.
        repairSeedInput(834729, 0, "base64:type15:QUJDCjA=", "ABC\n0");
        repairSeedInput(834729, 1, "base64:type15:QUJDCi0x", "ABC\n-1");
        repairSeedInput(873492, 0, "base64:type15:WFlaCjEgMw==", "XYZ\n1 3");
        repairSeedInput(873492, 1, "base64:type15:SEVMTE8KMSAw", "HELLO\n1 0");
    }

    private void repairSeedInput(long jsonId, int index, String encoded, String input) {
        String path = "$[" + index + "].input";
        jdbcTemplate.update("UPDATE learning_exercise e JOIN learning_item i ON i.item_pk = e.item_pk "
                        + "SET e.additional_cases = JSON_SET(e.additional_cases, ?, CAST(? AS CHAR CHARACTER SET utf8mb4)) "
                        + "WHERE i.json_id = ? AND JSON_UNQUOTE(JSON_EXTRACT(e.additional_cases, ?)) = ?",
                path, input, jsonId, path, encoded);
    }

    private void ensureColumn(String tableName, String columnName, String ddl) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = ? AND column_name = ?",
                Integer.class,
                tableName,
                columnName
        );
        if (count != null && count == 0) {
            jdbcTemplate.execute(ddl);
        }
    }
}
