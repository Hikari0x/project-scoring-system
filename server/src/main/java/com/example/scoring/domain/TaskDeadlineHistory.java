package com.example.scoring.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 任务改期审计：记录教师对提交截止 / 评分开始 / 评分截止的每一次调整。
 * 字段名与 Task 属性一致（submitDeadline / scoringStart / scoringDeadline）。
 */
@Entity
@Table(name = "task_deadline_history")
public class TaskDeadlineHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "task_id")
    private Task task;

    @Column(nullable = false, length = 32)
    private String field;

    @Column(name = "old_value")
    private LocalDateTime oldValue;

    @Column(name = "new_value", nullable = false)
    private LocalDateTime newValue;

    @Column(length = 500)
    private String reason;

    private Long operatorId;

    @Column(length = 50)
    private String operatorName;

    @Column(nullable = false)
    private LocalDateTime changedAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Task getTask() {
        return task;
    }

    public void setTask(Task task) {
        this.task = task;
    }

    public String getField() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public LocalDateTime getOldValue() {
        return oldValue;
    }

    public void setOldValue(LocalDateTime oldValue) {
        this.oldValue = oldValue;
    }

    public LocalDateTime getNewValue() {
        return newValue;
    }

    public void setNewValue(LocalDateTime newValue) {
        this.newValue = newValue;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Long getOperatorId() {
        return operatorId;
    }

    public void setOperatorId(Long operatorId) {
        this.operatorId = operatorId;
    }

    public String getOperatorName() {
        return operatorName;
    }

    public void setOperatorName(String operatorName) {
        this.operatorName = operatorName;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }

    public void setChangedAt(LocalDateTime changedAt) {
        this.changedAt = changedAt;
    }
}
