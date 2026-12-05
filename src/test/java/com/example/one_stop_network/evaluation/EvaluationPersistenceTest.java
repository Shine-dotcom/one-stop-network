package com.example.one_stop_network.evaluation;

import com.example.one_stop_network.auth.entity.User;
import com.example.one_stop_network.auth.repository.UserRepository;
import com.example.one_stop_network.evaluation.domain.*;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService;
import com.example.one_stop_network.evaluation.submission.EvaluationPeriodService;
import com.example.one_stop_network.evaluation.submission.EvaluationSubmissionService.*;
import com.example.one_stop_network.evaluation.repository.*;
import com.example.one_stop_network.evaluation.material.*;
import com.example.one_stop_network.security.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.mock.web.MockMultipartFile;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class EvaluationPersistenceTest {
    @Autowired UserRepository users;
    @Autowired EvaluationSubmissionService service;
    @Autowired EvaluationPeriodService periodService;
    @Autowired EvaluationMaterialService materials;
    @Autowired EvaluationMaterialRepository materialRepository;
    @Autowired EvaluationSubmissionRepository submissions;
    @Autowired EvaluationAuditRepository audits;
    @Autowired com.example.one_stop_network.evaluation.audit.EvaluationAuditLogRepository structuredAudits;
    @Autowired com.example.one_stop_network.evaluation.audit.EvaluationAuditService auditService;
    @Autowired EvaluationSubmissionTransitionRepository transitionLogs;
    @MockitoBean CurrentUserResolver currentUser;

    @Test void persistsReviewHistoryAndDeletesMaterialsWithSubmissionAtomically() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var user = new User(); user.setUsername("eval-test-" + suffix); user.setPassword("test-only");
        user.setDisplayName("事务测试"); user.setAuthorities("ROLE_ADMIN"); user = users.saveAndFlush(user);
        when(currentUser.requireCurrentUser()).thenReturn(new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), Set.of("ROLE_ADMIN")));
        var studentUser = new User();
        studentUser.setUsername("eval-stu-" + suffix);
        studentUser.setPassword("test-only");
        studentUser.setDisplayName("student");
        studentUser.setAuthorities("ROLE_STUDENT");
        studentUser = users.saveAndFlush(studentUser);
        var student = service.saveStudent(null, new StudentInput(studentUser.getId(), "T-"+suffix, "C-"+suffix, false));
        var period = periodService.savePeriod(null, new EvaluationPeriodService.PeriodInput("2026-2027", student.getClassName(), Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), null, true));
        var row = service.saveSubmission(null, new SubmissionInput(student.getId(), period.getId(), EvaluationCategory.MORAL, "测试申报", "说明"));
        service.review(row.getId(), new ReviewInput(ReviewStatus.APPROVED, new BigDecimal("2.5000"), null));
        var image = new BufferedImage(100,100,BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream(); ImageIO.write(image,"png",bytes);
        var material = materials.upload(row.getId(), new MockMultipartFile("file","test.png","image/png",bytes.toByteArray()));
        assertEquals(ReviewStatus.PENDING, submissions.findById(row.getId()).orElseThrow().getStatus());
        assertNull(submissions.findById(row.getId()).orElseThrow().getApprovedScore());
        assertTrue(materialRepository.existsById(material.id()));
        service.delete(row.getId(), "测试撤回，验证软删除");
        submissions.flush(); materialRepository.flush();
        var deletedSubmission = submissions.findById(row.getId()).orElseThrow();
        assertTrue(deletedSubmission.isDeleted());
        assertEquals("测试撤回，验证软删除", deletedSubmission.getDeleteReason());
        var deletedMaterial = materialRepository.findById(material.id()).orElseThrow();
        assertTrue(deletedMaterial.isDeleted());
        assertTrue(deletedMaterial.getContent() != null);
        assertTrue(audits.findBySubmissionIdOrderByCreatedAtAsc(row.getId()).stream().anyMatch(a -> "DELETED".equals(a.getAction())));
        var structured = structuredAudits.findBySubmissionIdOrderByOccurredAtAscIdAsc(row.getId());
        assertTrue(structured.stream().anyMatch(a -> "DELETE_SUBMISSION".equals(a.getOperationType())));
        var deletion = structured.stream().filter(a -> "DELETE_SUBMISSION".equals(a.getOperationType())).findFirst().orElseThrow();
        assertEquals("测试撤回，验证软删除", deletion.getReason());
        assertEquals("2026-2027", deletion.getAcademicYear());
        assertNotNull(deletion.getRetainUntil());
        assertNotNull(deletion.getBeforeSnapshot());
        assertNotNull(deletion.getAfterSnapshot());
        assertNotNull(deletion.getIpAddress());

        var page = auditService.query(new com.example.one_stop_network.evaluation.audit.EvaluationAuditService.Query(
                null, null, null, null, null, row.getId(), null, null, null, null, null, 0, 20));
        assertTrue(page.total() >= 1);
        var archives = auditService.archives();
        assertTrue(archives.years().stream().anyMatch(y -> "2026-2027".equals(y.academicYear())));
        var chain = transitionLogs.findBySubmissionIdOrderByCreatedAtAscIdAsc(row.getId());
        assertEquals(List.of("SUBMIT", "APPROVE", "MATERIAL_CHANGED", "WITHDRAW"),
                chain.stream().map(t -> t.getAction().name()).toList());
        assertNull(chain.get(chain.size() - 1).getToStatus());
    }

    @Test void duplicateReviewKeepsRetainedReferenceAndOriginalContentSnapshot() throws Exception {
        String suffix = UUID.randomUUID().toString();
        var user = new User(); user.setUsername("eval-dup-" + suffix); user.setPassword("test-only");
        user.setDisplayName("重复判定测试"); user.setAuthorities("ROLE_ADMIN"); user = users.saveAndFlush(user);
        when(currentUser.requireCurrentUser()).thenReturn(new CurrentUser(user.getId(), user.getUsername(), user.getDisplayName(), Set.of("ROLE_ADMIN")));
        var studentUser = new User();
        studentUser.setUsername("eval-dup-stu-" + suffix);
        studentUser.setPassword("test-only");
        studentUser.setDisplayName("student");
        studentUser.setAuthorities("ROLE_STUDENT");
        studentUser = users.saveAndFlush(studentUser);
        var student = service.saveStudent(null, new StudentInput(studentUser.getId(), "D-"+suffix, "D-"+suffix, false));
        var period = periodService.savePeriod(null, new EvaluationPeriodService.PeriodInput("2026-2027", student.getClassName(), Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), null, true));
        var retained = service.saveSubmission(null, new SubmissionInput(student.getId(), period.getId(), EvaluationCategory.MORAL, "志愿服务", "首次提交说明"));
        var duplicate = service.saveSubmission(null, new SubmissionInput(student.getId(), period.getId(), EvaluationCategory.MORAL, "志愿服务", "重复提交说明"));

        service.review(duplicate.getId(), new ReviewInput(ReviewStatus.DUPLICATE, null,
                "与 #" + retained.getId() + " 为同一活动重复提交", retained.getId()));

        var saved = submissions.findById(duplicate.getId()).orElseThrow();
        assertEquals(ReviewStatus.DUPLICATE, saved.getStatus());
        assertEquals(retained.getId(), saved.getDuplicateOfId());
        assertTrue(saved.getRejectionReason().startsWith("重复申报，不予计分："));
        assertEquals("重复提交说明", saved.getDescription());
        var marked = audits.findBySubmissionIdOrderByCreatedAtAsc(duplicate.getId()).stream()
                .filter(a -> "DUPLICATE_MARKED".equals(a.getAction())).findFirst().orElseThrow();
        assertTrue(marked.getDetail().contains("保留申报=#" + retained.getId()));
        assertTrue(marked.getDetail().contains("内容快照="));
        assertEquals(user.getId(), marked.getActorUserId());
        var transition = transitionLogs.findBySubmissionIdOrderByCreatedAtAscIdAsc(duplicate.getId()).stream()
                .filter(t -> t.getAction() == SubmissionTransitionAction.MARK_DUPLICATE).findFirst().orElseThrow();
        assertEquals(ReviewStatus.PENDING, transition.getFromStatus());
        assertEquals(ReviewStatus.DUPLICATE, transition.getToStatus());
        assertEquals(user.getId(), transition.getActorUserId());
    }
}
