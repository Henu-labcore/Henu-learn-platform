package com.hwz.recommendation.service;

import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.hwz.admin.service.AdminAccessService;
import com.hwz.common.context.BaseContext;
import com.hwz.common.mapper.UserMapper;
import com.hwz.personalized.service.KnowledgeMasteryQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 显式指定 -Dmastery.live=true 后只读核对已有学生记录，不启动项目定时任务。 */
@EnabledIfSystemProperty(named = "mastery.live", matches = "true")
@SpringJUnitConfig(WeakPointLiveTest.Config.class)
@TestPropertySource(locations = "classpath:application.properties",
        properties = "spring.datasource.hikari.read-only=true")
class WeakPointLiveTest {
    @TestConfiguration
    @ImportAutoConfiguration({DataSourceAutoConfiguration.class, JdbcTemplateAutoConfiguration.class,
            MybatisPlusAutoConfiguration.class})
    @MapperScan(basePackageClasses = UserMapper.class)
    @Import({AdminAccessService.class, KnowledgeMasteryQueryService.class, WeakPointService.class})
    static class Config {}

    @Autowired private JdbcTemplate db;
    @Autowired private WeakPointService service;

    @AfterEach
    void clearLogin() {
        BaseContext.clear();
    }

    @Test
    void matchesPersistedMasteryForAnActiveStudent() {
        Long studentId = db.queryForObject(
                "SELECT u.user_id FROM sys_user u JOIN student_knowledge_mastery m ON m.student_id=u.user_id "
                        + "WHERE u.role='USER' AND u.status='ACTIVE' "
                        + "ORDER BY (m.risk_level IN ('HIGH','MEDIUM')) DESC, u.user_id LIMIT 1", Long.class);
        BaseContext.setCurrentId(studentId);
        List<Long> expected = db.queryForList(
                "SELECT m.knowledge_point_id FROM student_knowledge_mastery m "
                        + "JOIN knowledge_point kp ON kp.knowledge_point_id=m.knowledge_point_id "
                        + "WHERE m.student_id=? AND m.risk_level IN ('HIGH','MEDIUM') "
                        + "ORDER BY (m.risk_level='HIGH') DESC, m.mastery_score, kp.sort_order, kp.knowledge_point_id "
                        + "LIMIT 3", Long.class, studentId);
        assertThat(service.getMyWeakPoints()).extracting(WeakPointService.WeakPoint::getKnowledgePointId)
                .containsExactlyElementsOf(expected);
    }
}
