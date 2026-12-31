package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.UserRole;
import com.example.scoring.dto.CreateTaskRequest;
import com.example.scoring.dto.ProjectView;
import com.example.scoring.dto.ReopenTaskRequest;
import com.example.scoring.dto.SubmitProjectRequest;
import com.example.scoring.dto.TaskView;
import com.example.scoring.dto.UpdateTaskRequest;
import com.example.scoring.security.AdminPolicy;
import com.example.scoring.security.SecurityUtils;
import com.example.scoring.service.ProjectImportService;
import com.example.scoring.service.ProjectService;
import com.example.scoring.service.TaskService;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 任务接口（v1.32 任务制）：
 * - 教师：创建任务（任务书 + 模板 + 三个时间）→ 发布 → 改期（受约束、留审计）→ 关闭评分 / 重开评分 / 看提交清单；
 * - 学生：查看可见任务（截止时间只读）→ 在任务下提交 Git 项目；
 * - 任务时间（提交截止 / 评分开始 / 评分截止）只能由教师设置和调整，学生端无任何写入入口。
 */
@RestController
public class TaskController {

    private final TaskService taskService;
    private final ProjectService projectService;
    private final ProjectImportService projectImportService;
    private final AdminPolicy adminPolicy;

    public TaskController(TaskService taskService,
                          ProjectService projectService,
                          ProjectImportService projectImportService,
                          AdminPolicy adminPolicy) {
        this.taskService = taskService;
        this.projectService = projectService;
        this.projectImportService = projectImportService;
        this.adminPolicy = adminPolicy;
    }

    // ---------- 教师端 ----------

    /** 创建任务（草稿）：任务书 + 模板 + 提交截止/评分开始/评分截止（均须未来）。 */
    @PostMapping("/api/teacher/tasks")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<TaskView> create(@Valid @RequestBody CreateTaskRequest request) {
        return ApiResponse.ok(taskService.create(request, SecurityUtils.currentUserId()));
    }

    /** 教师任务列表：全部状态（含草稿）。 */
    @GetMapping("/api/teacher/tasks")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<TaskView>> listForTeacher() {
        return ApiResponse.ok(taskService.listForTeacher());
    }

    /** 编辑任务 / 改期（仅任务发布教师或管理员）。 */
    @PatchMapping("/api/teacher/tasks/{id}")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<TaskView> update(@PathVariable Long id,
                                        @RequestBody UpdateTaskRequest request) {
        return ApiResponse.ok(taskService.update(id, request, SecurityUtils.currentUserId(),
                adminPolicy.isCurrentUserAdmin()));
    }

    /** 发布任务：DRAFT → PUBLISHED。 */
    @PostMapping("/api/teacher/tasks/{id}/publish")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<TaskView> publish(@PathVariable Long id) {
        return ApiResponse.ok(taskService.publish(id, SecurityUtils.currentUserId(),
                adminPolicy.isCurrentUserAdmin()));
    }

    /** 教师提前关闭评分：SCORING → FINISHED。 */
    @PostMapping("/api/teacher/tasks/{id}/close-scoring")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<TaskView> closeScoring(@PathVariable Long id) {
        return ApiResponse.ok(taskService.closeScoring(id, SecurityUtils.currentUserId(),
                adminPolicy.isCurrentUserAdmin()));
    }

    /** 已结束任务重新开启评分（须提供新的评分截止时间）。 */
    @PostMapping("/api/teacher/tasks/{id}/reopen")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<TaskView> reopen(@PathVariable Long id,
                                        @RequestBody ReopenTaskRequest request) {
        return ApiResponse.ok(taskService.reopen(id, request, SecurityUtils.currentUserId(),
                adminPolicy.isCurrentUserAdmin()));
    }

    /** 任务下全部提交物（含谁没交可对照学生名单）。 */
    @GetMapping("/api/teacher/tasks/{id}/submissions")
    @PreAuthorize("hasRole('TEACHER')")
    public ApiResponse<List<ProjectView>> submissions(@PathVariable Long id) {
        return ApiResponse.ok(projectService.listByTask(id, SecurityUtils.currentUserId(),
                adminPolicy.isCurrentUserAdmin()));
    }

    // ---------- 学生 / 通用 ----------

    /** 任务列表：教师见全部（含草稿）；学生仅见已发布且到可见时间的任务。 */
    @GetMapping("/api/tasks")
    public ApiResponse<List<TaskView>> list() {
        boolean teacher = SecurityUtils.currentUser().getRole() == UserRole.TEACHER;
        return ApiResponse.ok(teacher
                ? taskService.listForTeacher()
                : taskService.listForStudent(SecurityUtils.currentUserId()));
    }

    /** 任务详情（含本人提交 id 与改期记录）；学生不得访问草稿/未到可见时间的任务。 */
    @GetMapping("/api/tasks/{id}")
    public ApiResponse<TaskView> view(@PathVariable Long id) {
        boolean teacher = SecurityUtils.currentUser().getRole() == UserRole.TEACHER;
        return ApiResponse.ok(taskService.view(id, SecurityUtils.currentUserId(), teacher));
    }

    /** 学生按任务提交自己的 Git 项目：模板由任务决定；窗口由任务时间控制。 */
    @PostMapping("/api/student/tasks/{taskId}/submissions")
    @PreAuthorize("hasRole('STUDENT')")
    public ApiResponse<ProjectView> submit(@PathVariable Long taskId,
                                           @Valid @RequestBody SubmitProjectRequest request) {
        Long studentId = SecurityUtils.currentUserId();
        Project p = projectImportService.submitToTask(taskId, request, studentId);
        return ApiResponse.ok(projectService.view(p.getId(), false, studentId));
    }
}
