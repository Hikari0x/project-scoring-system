package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.domain.UserRole;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.security.AdminPolicy;
import com.example.scoring.security.SecurityUtils;
import com.example.scoring.service.ProjectCleanupService;
import com.example.scoring.service.ProjectService;
import com.example.scoring.service.RunEnvService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 提交物接口（原项目管理；v1.32 任务制后任务侧接口在 {@link TaskController}）：
 * - 列表：登录用户可见（学生仅评分中/已结束的提交与自己提交的；F 评分中保密）；
 * - README / 沙箱运行与回收：登录用户（学生仅已进入评分阶段的提交）；
 * - 删除：提交者本人（评分开始前）、任务发布教师、管理员；内置提交物任何人不可删。
 */
@RestController
public class ProjectController {

    private final ProjectService projectService;
    private final RunEnvService runEnvService;
    private final ProjectCleanupService projectCleanupService;
    private final AdminPolicy adminPolicy;

    public ProjectController(ProjectService projectService,
                             RunEnvService runEnvService,
                             ProjectCleanupService projectCleanupService,
                             AdminPolicy adminPolicy) {
        this.projectService = projectService;
        this.runEnvService = runEnvService;
        this.projectCleanupService = projectCleanupService;
        this.adminPolicy = adminPolicy;
    }

    @GetMapping("/api/projects")
    public ApiResponse<List<ProjectView>> list() {
        return ApiResponse.ok(projectService.listAll(isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 提交物 README 全文（Markdown 原文，前端渲染）。 */
    @GetMapping("/api/projects/{id}/readme")
    public ApiResponse<String> readme(@PathVariable Long id) {
        return ApiResponse.ok(projectService.readme(id, isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 启动沙箱运行（教师任意提交物；学生仅已进入评分阶段的提交物）。 */
    @PostMapping("/api/projects/{id}/run")
    public ApiResponse<ProjectView> run(@PathVariable Long id) {
        return ApiResponse.ok(runEnvService.start(id, isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 停止/回收沙箱（打分与回收解耦：任何时刻都可回收）。 */
    @PostMapping("/api/projects/{id}/stop")
    public ApiResponse<ProjectView> stop(@PathVariable Long id) {
        return ApiResponse.ok(runEnvService.stop(id, isTeacher(), SecurityUtils.currentUserId()));
    }

    /** 删除提交物（教师入口：任务发布教师 / 管理员）。 */
    @DeleteMapping("/api/teacher/projects/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        projectCleanupService.deleteProject(id, SecurityUtils.currentUserId(), adminPolicy.isCurrentUserAdmin());
        return ApiResponse.ok();
    }

    /** 删除提交物（学生入口：本人提交、且任务尚未进入评分阶段）。 */
    @DeleteMapping("/api/student/projects/{id}")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<Void> deleteStudentProject(@PathVariable Long id) {
        // 学生永远不是管理员，admin=false
        projectCleanupService.deleteProject(id, SecurityUtils.currentUserId(), false);
        return ApiResponse.ok();
    }

    private boolean isTeacher() {
        return SecurityUtils.currentUser().getRole() == UserRole.TEACHER;
    }
}
