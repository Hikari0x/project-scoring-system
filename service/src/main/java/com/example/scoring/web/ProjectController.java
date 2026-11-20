package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.dto.ImportProjectRequest;
import com.example.scoring.dto.OpenScoringRequest;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ReviewRequest;
import com.example.scoring.security.SecurityUtils;
import com.example.scoring.service.ProjectCleanupService;
import com.example.scoring.service.ProjectImportService;
import com.example.scoring.service.ProjectService;
import com.example.scoring.service.RunEnvService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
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

    public ProjectController(ProjectService projectService,
                             ProjectImportService projectImportService,
                             RunEnvService runEnvService,
                             ProjectCleanupService projectCleanupService) {
        this.projectService = projectService;
        this.projectImportService = projectImportService;
        this.runEnvService = runEnvService;
        this.projectCleanupService = projectCleanupService;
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

    /** 教师内部评测：≥60 发布到测试列表，<60 驳回可重评。 */
    @PostMapping("/api/teacher/projects/{id}/review")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<ProjectView> review(@PathVariable Long id,
                                           @Valid @RequestBody ReviewRequest request) {
        return ApiResponse.ok(projectService.review(id, request));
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

    /** 删除项目（仅教师，非内置）：级联清理容器/镜像/本地源码与全部评分数据。 */
    @DeleteMapping("/api/teacher/projects/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        projectCleanupService.deleteProject(id);
        return ApiResponse.ok();
    }

    private boolean isTeacher() {
        return SecurityUtils.currentUser().getRole()
                == com.example.scoring.domain.UserRole.TEACHER;
    }
}
