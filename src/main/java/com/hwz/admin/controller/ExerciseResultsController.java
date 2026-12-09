package com.hwz.admin.controller;

import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.PageResponse;
import com.hwz.common.Result;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/exercise-results")
public class ExerciseResultsController {
    private final JdbcTemplate jdbc;
    private final AdminAccessService access;

    public ExerciseResultsController(JdbcTemplate jdbc, AdminAccessService access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    @GetMapping
    public Result<PageResponse<Map<String, Object>>> students(@RequestParam(defaultValue = "1") int page,
                                                                @RequestParam(defaultValue = "") String keyword) {
        access.requireAdmin();
        int pageSize = 20;
        int currentPage = Math.max(1, page);
        String filter = "%" + keyword.trim() + "%";
        String students = "WHERE u.role = 'USER' AND (u.username LIKE ? OR u.display_name LIKE ? OR u.real_name LIKE ?) ";
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM sys_user u " + students, Long.class, filter, filter, filter);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT u.user_id AS userId, u.username, COALESCE(NULLIF(u.real_name, ''), u.display_name, u.username) AS studentName, "
                        + "COUNT(a.attempt_id) AS attempts, "
                        + "COUNT(CASE WHEN a.passed_cases = a.total_cases THEN 1 END) AS passes, "
                        + "COUNT(DISTINCT a.item_pk) AS triedItems, "
                        + "COUNT(DISTINCT CASE WHEN a.passed_cases = a.total_cases THEN a.item_pk END) AS passedItems, "
                        + "DATE_FORMAT(MAX(a.created_at), '%Y-%m-%d %H:%i:%s') AS lastAttempt "
                        + "FROM sys_user u LEFT JOIN learning_exercise_attempt a ON a.user_id = u.user_id AND a.graded = TRUE "
                        + students + "GROUP BY u.user_id ORDER BY u.user_id LIMIT ? OFFSET ?",
                filter, filter, filter, pageSize, (long) (currentPage - 1) * pageSize);
        return Result.ok(PageResponse.of(rows, total, currentPage, pageSize));
    }

    @GetMapping("/by-exercise")
    public Result<List<Map<String, Object>>> byExercise() {
        access.requireAdmin();
        return Result.ok(jdbc.queryForList(
                "SELECT e.item_pk AS itemPk, i.title, e.requirements, "
                        + "COALESCE(stats.participants, 0) AS participants, COALESCE(stats.attempts, 0) AS attempts, "
                        + "COALESCE(stats.passes, 0) AS passes, COALESCE(stats.ungraded, 0) AS ungraded, stats.lastAttempt "
                        + "FROM learning_exercise e JOIN learning_item i ON i.item_pk = e.item_pk "
                        + "LEFT JOIN (SELECT a.item_pk, COUNT(DISTINCT a.user_id) AS participants, "
                        + "COUNT(CASE WHEN a.graded THEN 1 END) AS attempts, "
                        + "COUNT(CASE WHEN a.graded AND a.passed_cases = a.total_cases THEN 1 END) AS passes, "
                        + "COUNT(CASE WHEN NOT a.graded THEN 1 END) AS ungraded, "
                        + "DATE_FORMAT(MAX(a.created_at), '%Y-%m-%d %H:%i:%s') AS lastAttempt "
                        + "FROM learning_exercise_attempt a JOIN sys_user u ON u.user_id = a.user_id "
                        + "WHERE u.role = 'USER' GROUP BY a.item_pk) stats ON stats.item_pk = e.item_pk "
                        + "ORDER BY i.title, e.item_pk"));
    }

    @GetMapping("/by-exercise/{itemPk}/students")
    public Result<List<Map<String, Object>>> exerciseStudents(@PathVariable long itemPk) {
        access.requireAdmin();
        return Result.ok(jdbc.queryForList(
                "WITH ranked AS (SELECT a.*, ROW_NUMBER() OVER (PARTITION BY user_id "
                        + "ORDER BY created_at DESC, attempt_id DESC) AS position "
                        + "FROM learning_exercise_attempt a WHERE a.item_pk = ?) "
                        + "SELECT u.user_id AS userId, u.username, "
                        + "COALESCE(NULLIF(u.real_name, ''), NULLIF(u.display_name, ''), u.username) AS studentName, "
                        + "COUNT(r.attempt_id) AS submissions, COUNT(CASE WHEN r.graded THEN 1 END) AS attempts, "
                        + "COUNT(CASE WHEN r.graded AND r.passed_cases = r.total_cases THEN 1 END) AS passes, "
                        + "MAX(CASE WHEN r.position = 1 AND r.graded THEN "
                        + "ROUND(100.0 * r.passed_cases / r.total_cases, 1) END) AS latestScore, "
                        + "MAX(CASE WHEN r.position = 1 THEN r.passed_cases END) AS latestPassed, "
                        + "MAX(CASE WHEN r.position = 1 THEN r.total_cases END) AS latestTotal, "
                        + "DATE_FORMAT(MAX(r.created_at), '%Y-%m-%d %H:%i:%s') AS lastAttempt "
                        + "FROM sys_user u LEFT JOIN ranked r ON r.user_id = u.user_id "
                        + "WHERE u.role = 'USER' GROUP BY u.user_id ORDER BY submissions DESC, u.username, u.user_id",
                itemPk));
    }

    @GetMapping("/{userId}")
    public Result<List<Map<String, Object>>> exercises(@PathVariable long userId) {
        access.requireAdmin();
        return Result.ok(jdbc.queryForList(
                "WITH ranked AS (SELECT a.*, ROW_NUMBER() OVER (PARTITION BY item_pk "
                        + "ORDER BY created_at DESC, attempt_id DESC) AS position FROM learning_exercise_attempt a "
                        + "JOIN sys_user u ON u.user_id = a.user_id WHERE a.user_id = ? AND a.graded = TRUE AND u.role = 'USER') "
                        + "SELECT r.item_pk AS itemPk, COALESCE(i.title, CONCAT('卡片 #', r.item_pk)) AS title, e.requirements, "
                        + "COUNT(*) AS attempts, SUM(r.passed_cases = r.total_cases) AS passes, "
                        + "MAX(CASE WHEN r.position = 1 THEN r.passed_cases END) AS latestPassed, "
                        + "MAX(CASE WHEN r.position = 1 THEN r.total_cases END) AS latestTotal, "
                        + "DATE_FORMAT(MAX(r.created_at), '%Y-%m-%d %H:%i:%s') AS lastAttempt "
                        + "FROM ranked r LEFT JOIN learning_item i ON i.item_pk = r.item_pk "
                        + "LEFT JOIN learning_exercise e ON e.item_pk = r.item_pk GROUP BY r.item_pk, i.title, e.requirements ORDER BY MAX(r.created_at) DESC, r.item_pk", userId));
    }
}
