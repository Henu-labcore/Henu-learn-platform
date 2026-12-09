package com.hwz.user.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LearningExerciseControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final AdminAccessService access = mock(AdminAccessService.class);
    private final LearningExerciseController controller = new LearningExerciseController(jdbc, access, new ObjectMapper());

    private void student() {
        User user = new User();
        user.setId(7L);
        user.setRole(User.Role.USER);
        when(access.requireUser()).thenReturn(user);
    }

    @Test
    void studentCannotPublishExercise() {
        when(access.requireAdmin()).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN));
        assertThrows(ResponseStatusException.class, () -> controller.save(53, new LearningExerciseController.Exercise()));
        verifyNoInteractions(jdbc);
    }

    @Test
    void attemptCannotClaimMorePassesThanCaseDetails() {
        student();
        LearningExerciseController.CaseResult test = new LearningExerciseController.CaseResult();
        test.setInput("ABC"); test.setExpected("XYZ"); test.setOutput("WRONG");
        test.setMessage("输出与预期不一致"); test.setPassed(false);
        LearningExerciseController.Attempt attempt = new LearningExerciseController.Attempt();
        attempt.setId(UUID.randomUUID()); attempt.setPassed(1); attempt.setTotal(1);
        attempt.setTests(Collections.singletonList(test));
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.recordAttempt(53, attempt));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        verifyNoInteractions(jdbc);
    }

    @Test
    void attemptForUnpublishedItemIsRejected() {
        student();
        when(jdbc.queryForObject(contains("status = 'PUBLISHED'"), eq(Integer.class), eq(53L))).thenReturn(0);
        LearningExerciseController.Attempt attempt = new LearningExerciseController.Attempt();
        attempt.setId(UUID.randomUUID()); attempt.setTotal(1);
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.recordAttempt(53, attempt));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }

    @Test
    void cannotReadAnotherStudentsAttempt() {
        student();
        UUID attemptId = UUID.randomUUID();
        // No row for the current user: the controller must not fall back to a lookup by UUID alone.
        when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), eq(7L), eq(53L), eq(attemptId.toString())))
                .thenReturn(Collections.emptyList());
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.attemptDetails(53, attemptId));
        assertEquals(HttpStatus.NOT_FOUND, error.getStatus());
        verify(jdbc).query(contains("user_id = ? AND item_pk = ? AND attempt_id = ?"),
                any(org.springframework.jdbc.core.RowMapper.class), eq(7L), eq(53L), eq(attemptId.toString()));
    }

    @Test
    void rejectsMoreThanTenTestCases() {
        when(jdbc.queryForObject(anyString(), eq(Integer.class), eq(53L))).thenReturn(1);
        LearningExerciseController.Exercise exercise = new LearningExerciseController.Exercise("题目", "", "", Collections.nCopies(10, new LearningExerciseController.TestCase()));
        ResponseStatusException error = assertThrows(ResponseStatusException.class, () -> controller.save(53, exercise));
        assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
        verify(jdbc, never()).update(anyString(), any(Object[].class));
    }
}
