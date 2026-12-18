package com.hwz.recommendation.service;

import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.context.BaseContext;
import com.hwz.common.entity.User;
import com.hwz.common.mapper.UserMapper;
import com.hwz.personalized.service.KnowledgeMasteryQueryService;
import com.hwz.recommendation.service.WeakPointService.WeakPoint;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class WeakPointServiceTest {
    private final UserMapper users = mock(UserMapper.class);
    private final KnowledgeMasteryQueryService mastery = mock(KnowledgeMasteryQueryService.class);
    private final WeakPointService service = new WeakPointService(new AdminAccessService(users), mastery);

    @AfterEach
    void clearLogin() {
        BaseContext.clear();
    }

    @Test
    void prioritizesRiskThenScoreAndLimitsToThree() {
        login(1L, User.Role.USER, User.Status.ACTIVE);
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data", Arrays.asList(
                point(1, "MEDIUM", "65"), point(2, "HIGH", "55.25"),
                point(3, "HIGH", "55.20"), point(4, "MEDIUM", "50"))));

        List<WeakPoint> points = service.getMyWeakPoints();
        assertThat(points).extracting(WeakPoint::getKnowledgePointId).containsExactly(3L, 2L, 4L);
        assertThat(points.get(0)).isEqualTo(new WeakPoint(3L, "知识点3", "描述3", new BigDecimal("55.20"), "HIGH"));
    }

    @Test
    void preservesSourceOrderOnTiesAndIncludesZeroWhenHighRisk() {
        login(1L, User.Role.USER, User.Status.ACTIVE);
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data", Arrays.asList(
                point(5, "HIGH", "0"), point(2, "HIGH", "0"), point(1, "UNKNOWN", "0"))));
        assertThat(service.getMyWeakPoints()).extracting(WeakPoint::getKnowledgePointId)
                .containsExactly(5L, 2L);
    }

    @Test
    void returnsEmptyForNoRecordsOrNoWeakPoints() {
        login(1L, User.Role.USER, User.Status.ACTIVE);
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data", Collections.emptyList()));
        assertThat(service.getMyWeakPoints()).isEmpty();
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data", Arrays.asList(
                point(2, "UNKNOWN", "0"), point(3, "LOW", "92"))));
        assertThat(service.getMyWeakPoints()).isEmpty();
    }

    @Test
    void usesOnlyCurrentStudentsRecordsWhenLoginChanges() {
        login(1L, User.Role.USER, User.Status.ACTIVE);
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data",
                Collections.singletonList(point(5, "MEDIUM", "62"))));
        assertThat(service.getMyWeakPoints()).extracting(WeakPoint::getKnowledgePointId).containsExactly(5L);
        login(2L, User.Role.USER, User.Status.ACTIVE);
        when(mastery.getStudentMastery(2L)).thenReturn(Collections.singletonMap("data",
                Collections.singletonList(point(8, "HIGH", "12"))));
        assertThat(service.getMyWeakPoints()).extracting(WeakPoint::getKnowledgePointId).containsExactly(8L);
    }

    @Test
    void toleratesAlternativeNumericTypesAndMissingOptionalFields() {
        login(1L, User.Role.USER, User.Status.ACTIVE);
        Map<String, Object> first = new HashMap<>();
        first.put("knowledgePointId", 7);
        first.put("knowledgePointName", "知识点7");
        first.put("riskLevel", "HIGH");
        first.put("masteryScore", 40.5d);

        Map<String, Object> second = new HashMap<>();
        second.put("knowledgePointId", "8");
        second.put("knowledgePointName", "知识点8");
        second.put("description", "描述8");
        second.put("riskLevel", "MEDIUM");
        second.put("masteryScore", "62.25");

        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data", Arrays.asList(first, second)));
        List<WeakPoint> points = service.getMyWeakPoints();
        assertThat(points).extracting(WeakPoint::getKnowledgePointId).containsExactly(7L, 8L);
        assertThat(points.get(0).getMasteryScore()).isEqualByComparingTo("40.5");
        assertThat(points.get(1).getMasteryScore()).isEqualByComparingTo("62.25");
        assertThat(points.get(0).getDescription()).isNull();
    }

    @Test
    void skipsMalformedRowsAndHandlesMissingMasteryPayload() {
        login(1L, User.Role.USER, User.Status.ACTIVE);
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data", "not-a-list"));
        assertThat(service.getMyWeakPoints()).isEmpty();
        when(mastery.getStudentMastery(1L)).thenReturn(null);
        assertThat(service.getMyWeakPoints()).isEmpty();

        Map<String, Object> missingId = new HashMap<>();
        missingId.put("knowledgePointName", "无ID");
        missingId.put("riskLevel", "HIGH");
        missingId.put("masteryScore", 30);
        Map<String, Object> badScore = new HashMap<>();
        badScore.put("knowledgePointId", 9L);
        badScore.put("knowledgePointName", "分数异常");
        badScore.put("riskLevel", "HIGH");
        badScore.put("masteryScore", "abc");
        when(mastery.getStudentMastery(1L)).thenReturn(Collections.singletonMap("data",
                Arrays.asList(missingId, "garbage", badScore, point(3, "HIGH", "55"))));
        assertThat(service.getMyWeakPoints()).extracting(WeakPoint::getKnowledgePointId).containsExactly(3L);
    }

    @Test
    void rejectsUnauthenticatedAdminAndInactiveAccountsBeforeQuerying() {
        assertThat(assertThrows(ResponseStatusException.class, service::getMyWeakPoints).getStatus())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        login(1L, User.Role.ADMIN, User.Status.ACTIVE);
        assertThat(assertThrows(ResponseStatusException.class, service::getMyWeakPoints).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
        login(2L, User.Role.USER, User.Status.INACTIVE);
        assertThat(assertThrows(ResponseStatusException.class, service::getMyWeakPoints).getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
        verifyNoInteractions(mastery);
    }

    private void login(Long id, User.Role role, User.Status status) {
        BaseContext.setCurrentId(id);
        when(users.selectById(id)).thenReturn(User.builder().id(id).role(role).status(status).build());
    }

    private Map<String, Object> point(long id, String risk, String score) {
        Map<String, Object> row = new HashMap<>();
        row.put("knowledgePointId", id);
        row.put("knowledgePointName", "知识点" + id);
        row.put("description", "描述" + id);
        row.put("riskLevel", risk);
        row.put("masteryScore", new BigDecimal(score));
        return row;
    }
}
