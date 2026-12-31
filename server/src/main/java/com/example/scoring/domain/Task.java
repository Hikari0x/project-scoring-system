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
 * 任务表 tasks：教师发布的项目任务（作业）。
 * 教师提供任务书 + 评分模板 + 时间窗（提交截止 / 评分开始 / 评分截止），
 * 学生按任务提交自己的 Git 项目，其他学生在评分窗口内互评。
 * 截止时间（三个）是任务的属性，只能由教师创建/修改，学生端只读。
 */
@Entity
@Table(name = "tasks")
public class Task {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 128)
    private String title;

    /** 任务书 / 要求 */
    @Column(nullable = false, length = 2000)
    private String description;

    /** 发布任务的教师 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "publisher_id")
    private User publisher;

    /** 评分模板（提交物维度快照的来源；学生不可自选模板） */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "template_id")
    private ScoreTemplate template;

    /** 对学生可见时间（可空 = 发布即可见） */
    private LocalDateTime visibleAt;

    /** 提交截止时间（必填，教师设置；到点后除 allowLate 外不再接收提交） */
    @Column(nullable = false)
    private LocalDateTime submitDeadline;

    /** 评分开始时间（必填；必须 >= submitDeadline，保证所有提交物都可见后再互评） */
    @Column(nullable = false)
    private LocalDateTime scoringStart;

    /** 评分截止时间（必填；必须 > scoringStart，到点自动冻结 F 并结算 u） */
    @Column(nullable = false)
    private LocalDateTime scoringDeadline;

    /** 是否允许迟交（提交截止后、评分截止前仍可提交，提交物标记 late=true） */
    @Column(nullable = false)
    private boolean allowLate = false;

    /** 每位学生在该任务下最多可提交的项目数（默认 1） */
    @Column(nullable = false)
    private int maxSubmissions = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TaskStatus status;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    /** 评分冻结时间（到期自动冻结 / 教师手动关闭 / 重开时清空） */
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

    public LocalDateTime getVisibleAt() {
        return visibleAt;
    }

    public void setVisibleAt(LocalDateTime visibleAt) {
        this.visibleAt = visibleAt;
    }

    public LocalDateTime getSubmitDeadline() {
        return submitDeadline;
    }

    public void setSubmitDeadline(LocalDateTime submitDeadline) {
        this.submitDeadline = submitDeadline;
    }

    public LocalDateTime getScoringStart() {
        return scoringStart;
    }

    public void setScoringStart(LocalDateTime scoringStart) {
        this.scoringStart = scoringStart;
    }

    public LocalDateTime getScoringDeadline() {
        return scoringDeadline;
    }

    public void setScoringDeadline(LocalDateTime scoringDeadline) {
        this.scoringDeadline = scoringDeadline;
    }

    public boolean isAllowLate() {
        return allowLate;
    }

    public void setAllowLate(boolean allowLate) {
        this.allowLate = allowLate;
    }

    public int getMaxSubmissions() {
        return maxSubmissions;
    }

    public void setMaxSubmissions(int maxSubmissions) {
        this.maxSubmissions = maxSubmissions;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        this.status = status;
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
}
