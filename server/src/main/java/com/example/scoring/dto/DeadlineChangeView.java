package com.example.scoring.dto;

import java.time.LocalDateTime;

/**
 * 任务改期记录：field 取值 submitDeadline / scoringStart / scoringDeadline。
 */
public record DeadlineChangeView(
        String field,
        LocalDateTime oldValue,
        LocalDateTime newValue,
        String reason,
        String operatorName,
        LocalDateTime changedAt) {
}
