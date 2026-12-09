package com.hwz.user.controller;

import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.Result;
import com.hwz.common.PageResponse;
import com.hwz.common.entity.User;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/learning-items/{itemPk}/exercise")
public class LearningExerciseController {
    private final JdbcTemplate jdbc;
    private final AdminAccessService access;

    private final ObjectMapper json;

    public LearningExerciseController(JdbcTemplate jdbc, AdminAccessService access, ObjectMapper json) {
        this.jdbc = jdbc;
        this.access = access;
        this.json = json;
    }

    @GetMapping
    public Result<Exercise> get(@PathVariable long itemPk) {
        User user = access.requireUser();
        requireItem(itemPk, user.getRole() == User.Role.ADMIN);
        List<Exercise> exercises = jdbc.query(
                "SELECT requirements, test_input, expected_output, additional_cases FROM learning_exercise WHERE item_pk = ?",
                (row, index) -> new Exercise(row.getString(1), row.getString(2), row.getString(3), readCases(row.getString(4))), itemPk);
        return Result.ok(exercises.isEmpty() ? new Exercise("", "", "", Collections.emptyList()) : exercises.get(0));
    }

    @PutMapping
    public Result<Exercise> save(@PathVariable long itemPk, @RequestBody Exercise exercise) throws JsonProcessingException {
        access.requireAdmin();
        requireItem(itemPk, true);
        if (exercise.requirements == null || exercise.requirements.trim().isEmpty()
                || exercise.requirements.length() > 8000 || exercise.input == null
                || exercise.input.length() > 8000 || exercise.output == null || exercise.output.length() > 8000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写题目要求，每项最多 8000 字符");
        }
        if (exercise.additionalCases == null) {
            exercise.additionalCases = Collections.emptyList();
        }
        if (exercise.additionalCases.size() > 9 || exercise.additionalCases.stream().anyMatch(test ->
                test == null || test.input == null || test.input.length() > 8000
                        || test.output == null || test.output.length() > 8000)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "最多支持 10 组用例，单项最多 8000 字符");
        }
        jdbc.update("INSERT INTO learning_exercise (item_pk, requirements, test_input, expected_output, additional_cases) "
                        + "VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE requirements = VALUES(requirements), "
                        + "test_input = VALUES(test_input), expected_output = VALUES(expected_output), additional_cases = VALUES(additional_cases)",
                itemPk, exercise.requirements, exercise.input, exercise.output, json.writeValueAsString(exercise.additionalCases));
        return Result.ok(exercise);
    }

    @GetMapping("/attempts")
    public Result<PageResponse<Map<String, Object>>> attempts(@PathVariable long itemPk,
                                                             @RequestParam(defaultValue = "1") int page) {
        User user = access.requireUser();
        int currentPage = Math.max(1, page);
        int pageSize = 20;
        String filter = " FROM learning_exercise_attempt WHERE user_id = ? AND item_pk = ?";
        Long total = jdbc.queryForObject("SELECT COUNT(*)" + filter, Long.class, user.getId(), itemPk);
        List<Map<String, Object>> records = jdbc.queryForList(
                "SELECT attempt_id AS id, passed_cases AS passed, total_cases AS total, graded, "
                        + "DATE_FORMAT(created_at, '%Y-%m-%d %H:%i:%s') AS createdAt" + filter
                        + " ORDER BY created_at DESC, attempt_id DESC LIMIT ? OFFSET ?",
                user.getId(), itemPk, pageSize, (long) (currentPage - 1) * pageSize);
        return Result.ok(PageResponse.of(records, total, currentPage, pageSize));
    }

    @GetMapping("/attempts/{attemptId}")
    public Result<List<CaseResult>> attemptDetails(@PathVariable long itemPk, @PathVariable UUID attemptId)
            throws JsonProcessingException {
        User user = access.requireUser();
        List<String> records = jdbc.query(
                "SELECT case_results FROM learning_exercise_attempt WHERE user_id = ? AND item_pk = ? AND attempt_id = ?",
                (row, index) -> row.getString(1), user.getId(), itemPk, attemptId.toString());
        if (records.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "测评记录不存在");
        }
        String results = records.get(0);
        return Result.ok(results == null ? Collections.emptyList()
                : json.readValue(results, new TypeReference<List<CaseResult>>() {}));
    }

    @PostMapping("/attempts")
    public Result<Boolean> recordAttempt(@PathVariable long itemPk, @RequestBody Attempt attempt) throws JsonProcessingException {
        User user = access.requireUser();
        if (attempt.id == null || attempt.total < 1 || attempt.total > 10
                || attempt.passed < 0 || attempt.passed > attempt.total) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "无效的测评结果");
        }
        if (attempt.tests != null && (attempt.tests.size() != attempt.total
                || attempt.tests.stream().anyMatch(test -> test == null || !test.valid())
                || attempt.tests.stream().filter(CaseResult::isPassed).count() != attempt.passed)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用例明细与测评结果不一致");
        }
        String results = attempt.tests == null ? null : json.writeValueAsString(attempt.tests);
        requireItem(itemPk, user.getRole() == User.Role.ADMIN);
        int rows = jdbc.update("INSERT INTO learning_exercise_attempt "
                        + "(attempt_id, user_id, item_pk, passed_cases, total_cases, case_results, graded) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) "
                        + "ON DUPLICATE KEY UPDATE attempt_id = learning_exercise_attempt.attempt_id",
                attempt.id.toString(), user.getId(), itemPk, attempt.passed, attempt.total, results, attempt.graded);
        if (rows == 0 && jdbc.queryForObject("SELECT COUNT(*) FROM learning_exercise_attempt "
                + "WHERE attempt_id = ? AND user_id = ? AND item_pk = ?",
                Integer.class, attempt.id.toString(), user.getId(), itemPk) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "测评记录编号冲突");
        }
        return Result.ok(true);
    }

    @Data
    public static class Attempt {
        private UUID id;
        private int passed;
        private int total;
        private boolean graded = true;
        private List<CaseResult> tests;
    }

    @Data
    public static class CaseResult {
        private String input;
        private String expected;
        private String output;
        private String error;
        private String message;
        private boolean passed;

        private boolean valid() {
            return input != null && input.length() <= 8000 && expected != null && expected.length() <= 8000
                    && (output == null || output.length() <= 32000)
                    && (error == null || error.length() <= 2000)
                    && message != null && message.length() <= 100;
        }
    }

    private List<TestCase> readCases(String value) {
        if (value == null) {
            return Collections.emptyList();
        }
        try {
            return json.readValue(value, new TypeReference<List<TestCase>>() {});
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("无法读取练习题用例", error);
        }
    }

    private void requireItem(long itemPk, boolean admin) {
        String sql = "SELECT COUNT(*) FROM learning_item WHERE item_pk = ?";
        if (!admin) {
            sql += " AND status = 'PUBLISHED'";
        }
        if (jdbc.queryForObject(sql, Integer.class, itemPk) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "知识卡片不存在");
        }
    }

    @Data
    public static class Exercise {
        private String requirements;
        private String input;
        private String output;

        private List<TestCase> additionalCases;

        public Exercise() {
        }

        public Exercise(String requirements, String input, String output, List<TestCase> additionalCases) {
            this.requirements = requirements;
            this.input = input;
            this.output = output;
            this.additionalCases = additionalCases;
        }
    }
    @Data
    public static class TestCase {
        private String input;
        private String output;
    }
}
