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
 * 项目表 projects：
 * 元数据（Git 地址、源码路径、启动命令、运行状态、端口）入库，源码放文件系统 data/projects/{id}/workspace。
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

    /** Git 仓库地址（唯一导入来源）；内置项目为 builtin://library-system */
    @Column(nullable = false, length = 500)
    private String repoUrl;

    /** 演示材料链接（B 站视频/截图页/发布页等）：不可运行项目（移动端/桌面/游戏）的主要评分证据 */
    @Column(length = 500)
    private String demoUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ProjectStatus status;

    /** 归属人：添加项目的教师或提交项目的学生（v1.22）；删除权限按此判定 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "publisher_id")
    private User publisher;

    /** 审核人：学生项目通过/驳回时记录的教师或管理员（v1.22） */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    private User reviewer;

    /** 来源评分模板（维度快照见 project_template_items） */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "template_id")
    private ScoreTemplate template;

    /** 教师内部评测总分（隐藏，不计入 F） */
    private Double reviewScore;

    /** 评测意见 / 驳回原因 */
    @Column(length = 500)
    private String reviewNote;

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

    /** 关闭评分时间，可空 */
    private LocalDateTime closedAt;

    /** 评分截止时间（开启评分时设置，可空；到期自动结束评分） */
    private LocalDateTime scoringDeadline;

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

    public User getPublisher() {
        return publisher;
    }

    public void setPublisher(User publisher) {
        this.publisher = publisher;
    }

    public User getReviewer() {
        return reviewer;
    }

    public void setReviewer(User reviewer) {
        this.reviewer = reviewer;
    }

    public ScoreTemplate getTemplate() {
        return template;
    }

    public void setTemplate(ScoreTemplate template) {
        this.template = template;
    }

    public Double getReviewScore() {
        return reviewScore;
    }

    public void setReviewScore(Double reviewScore) {
        this.reviewScore = reviewScore;
    }

    public String getReviewNote() {
        return reviewNote;
    }

    public void setReviewNote(String reviewNote) {
        this.reviewNote = reviewNote;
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

    public LocalDateTime getClosedAt() {
        return closedAt;
    }

    public void setClosedAt(LocalDateTime closedAt) {
        this.closedAt = closedAt;
    }

    public LocalDateTime getScoringDeadline() {
        return scoringDeadline;
    }

    public void setScoringDeadline(LocalDateTime scoringDeadline) {
        this.scoringDeadline = scoringDeadline;
    }
}
