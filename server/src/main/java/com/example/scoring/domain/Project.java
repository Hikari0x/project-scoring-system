package com.example.scoring.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 项目表 projects（v1.32 起语义为「任务提交物 submission」）：
 * 学生在教师发布的任务（Task）下提交自己的 Git 仓库，评分模板/时间窗均由任务决定，
 * 提交物本身只保留代码与运行信息（仓库地址、源码路径、启动命令、运行状态、端口、维度快照）。
 * 提交物状态跟随任务生命周期：SUBMITTED → SCORING → FINISHED。
 */
@Entity
@Table(name = "projects")
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 2000)
    private String description;

    /** Git 仓库地址（唯一提交来源）；内置项目为 builtin://library-system */
    @Column(nullable = false, length = 500)
    private String repoUrl;

    /** 演示材料链接（B 站视频/截图页/发布页等）：不可运行项目（移动端/桌面/游戏）的主要评分证据 */
    @Column(length = 500)
    private String demoUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ProjectStatus status;

    /** 所属任务（v1.32）；历史遗留项目可为空，仅教师可见 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "task_id")
    private Task task;

    /** 归属人：提交项目的学生（内置项目为初始教师） */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "publisher_id")
    private User publisher;

    /** 来源评分模板（维度快照见 project_template_items） */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id")
    private ScoreTemplate template;

    /** 源码工作目录（文件系统路径） */
    @Column(length = 500)
    private String sourcePath;

    /** 启动命令模板（含 {port} 占位符） */
    @Column(length = 500)
    private String runCommand;

    @Enumerated(EnumType.STRING)
    @Column(length = 16)
    private RunStatus runStatus = RunStatus.NOT_STARTED;

    /** 沙箱端口 */
    private Integer runPort;

    /** 内置测试项目标志（回收时重置一次性数据库） */
    @Column(nullable = false)
    private boolean builtin = false;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    /** 提交时间（学生提交时刻） */
    private LocalDateTime submittedAt;

    /** 是否迟交（提交截止后按 allowLate 补交） */
    @Column(nullable = false)
    private boolean late = false;

    /** 关闭评分时间，可空（随任务冻结同步） */
    private LocalDateTime closedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getRepoUrl() {
        return repoUrl;
    }

    public void setRepoUrl(String repoUrl) {
        this.repoUrl = repoUrl;
    }

    public String getDemoUrl() {
        return demoUrl;
    }

    public void setDemoUrl(String demoUrl) {
        this.demoUrl = demoUrl;
    }

    public ProjectStatus getStatus() {
        return status;
    }

    public void setStatus(ProjectStatus status) {
        this.status = status;
    }

    public Task getTask() {
        return task;
    }

    public void setTask(Task task) {
        this.task = task;
    }

    public User getPublisher() {
        return publisher;
    }

    public void setPublisher(User publisher) {
        this.publisher = publisher;
    }

    public ScoreTemplate getTemplate() {
        return template;
    }

    public void setTemplate(ScoreTemplate template) {
        this.template = template;
    }

    public String getSourcePath() {
        return sourcePath;
    }

    public void setSourcePath(String sourcePath) {
        this.sourcePath = sourcePath;
    }

    public String getRunCommand() {
        return runCommand;
    }

    public void setRunCommand(String runCommand) {
        this.runCommand = runCommand;
    }

    public RunStatus getRunStatus() {
        return runStatus;
    }

    public void setRunStatus(RunStatus runStatus) {
        this.runStatus = runStatus;
    }

    public Integer getRunPort() {
        return runPort;
    }

    public void setRunPort(Integer runPort) {
        this.runPort = runPort;
    }

    public boolean isBuiltin() {
        return builtin;
    }

    public void setBuiltin(boolean builtin) {
        this.builtin = builtin;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(LocalDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }

    public boolean isLate() {
        return late;
    }

    public void setLate(boolean late) {
        this.late = late;
    }

    public LocalDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(LocalDateTime closedAt) {
        this.closedAt = closedAt;
    }
}
