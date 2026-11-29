package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.dto.ImportProjectRequest;
import com.example.scoring.dto.OpenScoringRequest;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.RejectRequest;
import com.example.scoring.dto.ReviewRequest;
import com.example.scoring.dto.UpdateProjectRequest;
import com.example.scoring.security.AdminPolicy;
import com.example.scoring.security.SecurityUtils;
import com.example.scoring.service.ProjectCleanupService;
import com.example.scoring.service.ProjectImportService;
import com.example.scoring.service.ProjectService;
import com.example.scoring.service.RunEnvService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 项目管理接口：
 * - 列表：登录用户可见（学生仅已发布项目；F 评分中保密；评测信息仅教师可见）；
 * - 导入/评测/开启/关闭评分：仅教师；
 * - 沙箱运行/回收：教师 + 学生（用户仅已发布项目）。
 */
@RestController
public class ProjectController {

    private final ProjectService projectService;
    private final ProjectImportService projectImportService;
    private final RunEnvService runEnvService;
    private final ProjectCleanupService projectCleanupService;
    private final AdminPolicy adminPolicy;

    public ProjectController(ProjectService projectService,
                             ProjectImportService projectImportService,
                             RunEnvService runEnvService,
                             ProjectCleanupService projectCleanupService,
                             AdminPolicy adminPolicy) {
        this.projectService = projectService;
        this.projectImportService = projectImportService;
        this.runEnvService = runEnvService;
        this.projectCleanupService = projectCleanupService;
        this.adminPolicy = adminPolicy;
    }

    @GetMapping("/api/projects")
    public ApiResponse<List<ProjectView>> list() {
        return ApiResponse.ok(projectService.listAll(isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 添加 Git 项目（仅教师）：clone → 识别技术栈 → 维度快照 → IMPORTED。 */
    @PostMapping("/api/teacher/projects/import")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> importProject(@Valid @RequestBody ImportProjectRequest request) {
        return ApiResponse.ok(projectService.view(
                projectImportService.importProject(request, SecurityUtils.currentUserId()).getId(),
                true, SecurityUtils.currentUserId()));
    }

    /** 学生提交自己的 Git 项目（v1.22）：进入 AWAITING_REVIEW，归属人为当前学生。 */
    @PostMapping("/api/student/projects/import")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ProjectView> submitStudentProject(@Valid @RequestBody ImportProjectRequest request) {
        Long studentId = SecurityUtils.currentUserId();
        return ApiResponse.ok(projectService.view(
                projectImportService.submitStudentProject(request, studentId).getId(),
                false, studentId));
    }

    /** 编辑项目资料（仅教师）：标题/描述/演示链接（不可运行项目的核心评分证据）。 */
    @PatchMapping("/api/teacher/projects/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> updateMeta(@PathVariable Long id,
                                               @RequestBody UpdateProjectRequest request) {
        return ApiResponse.ok(projectService.updateMeta(id, request));
    }

    /** 项目 README 全文（Markdown 原文，前端渲染）：所有类型项目的核心评分材料；学生仅已发布项目。 */
    @GetMapping("/api/projects/{id}/readme")
    public ApiResponse<String> readme(@PathVariable Long id) {
        return ApiResponse.ok(projectService.readme(id, isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 教师内部评测：≥60 发布到测试列表，<60 驳回可重评。 */
    @PostMapping("/api/teacher/projects/{id}/review")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> review(@PathVariable Long id,
                                           @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.ok(projectService.review(id, request));
    }

    // ===== v1.22 学生项目审核（教师/管理员） =====

    /** 对待审核项目逐维度打分（参考分，不阻断发布、不计 F）。 */
    @PostMapping("/api/projects/{id}/audit-score")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> auditScore(@PathVariable Long id,
                                               @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.ok(projectService.auditScore(id, request, SecurityUtils.currentUserId()));
    }

    /** 审核通过：AWAITING_REVIEW → PENDING。 */
    @PostMapping("/api/projects/{id}/approve")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> approve(@PathVariable Long id) {
        return ApiResponse.ok(projectService.approve(id, SecurityUtils.currentUserId()));
    }

    /** 审核驳回：AWAITING_REVIEW → REJECTED，须填原因。 */
    @PostMapping("/api/projects/{id}/reject")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> reject(@PathVariable Long id,
                                           @Valid @RequestBody RejectRequest request) {
        return ApiResponse.ok(projectService.reject(id, request.reason(), SecurityUtils.currentUserId()));
    }

    /** 学生重新提交被驳回的项目：REJECTED → AWAITING_REVIEW。 */
    @PostMapping("/api/student/projects/{id}/resubmit")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ProjectView> resubmit(@PathVariable Long id) {
        return ApiResponse.ok(projectService.resubmit(id, SecurityUtils.currentUserId()));
    }

    /** 开启评分：PENDING/FINISHED → SCORING，须传未来截止时间（到期自动结束）。 */
    @PostMapping("/api/projects/{id}/open")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> open(@PathVariable Long id,
                                         @Valid @RequestBody OpenScoringRequest request) {
        return ApiResponse.ok(projectService.openScoring(id, request.deadline()));
    }

    @PostMapping("/api/projects/{id}/close")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> close(@PathVariable Long id) {
        return ApiResponse.ok(projectService.closeScoring(id));
    }

    /** 启动沙箱运行（教师任意项目；学生仅已发布项目）。 */
    @PostMapping("/api/projects/{id}/run")
    public ApiResponse<ProjectView> run(@PathVariable Long id) {
        return ApiResponse.ok(runEnvService.start(id, isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 停止/回收沙箱（打分与回收解耦：任何时刻都可回收）。 */
    @PostMapping("/api/projects/{id}/stop")
    public ApiResponse<ProjectView> stop(@PathVariable Long id) {
        return ApiResponse.ok(runEnvService.stop(id, isTeacher(), SecurityUtils.currentUserId()));
    }

    /**
     * 删除项目（v1.22）：归属人本人或管理员可删，其余 403；内置项目谁都不能删。
     * 教师与学生各有入口，权限判定统一在 service 层（后端唯一权威）。
     */
    @DeleteMapping("/api/teacher/projects/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        projectCleanupService.deleteProject(id, SecurityUtils.currentUserId(), adminPolicy.isCurrentUserAdmin());
        return ApiResponse.ok();
    }

    @DeleteMapping("/api/student/projects/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Void> deleteStudentProject(@PathVariable Long id) {
        // 学生永远不是管理员，admin=false
        projectCleanupService.deleteProject(id, SecurityUtils.currentUserId(), false);
        return ApiResponse.ok();
    }

    private boolean isTeacher() {
        return SecurityUtils.currentUser().getRole()
                == com.example.scoring.domain.UserRole.TEACHER;
    }
}
