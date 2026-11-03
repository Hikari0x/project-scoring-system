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

/**
 * 维度打分明细 score_items：一次评分的每个维度分值（0~100 整数）。
 */
@Entity
@Table(name = "score_items")
public class ScoreItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "score_id")
    private Score score;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_template_item_id")
    private ProjectTemplateItem projectTemplateItem;

    /** H2 中 value 为保留字，列名使用 score_value。 */
    @Column(name = "score_value", nullable = false)
    private int value;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Score getScore() {
        return score;
    }

    public void setScore(Score score) {
        this.score = score;
    }

    public ProjectTemplateItem getProjectTemplateItem() {
        return projectTemplateItem;
    }

    public void setProjectTemplateItem(ProjectTemplateItem projectTemplateItem) {
        this.projectTemplateItem = projectTemplateItem;
    }

    public int getValue() {
        return value;
    }

    public void setValue(int value) {
        this.value = value;
    }
}
