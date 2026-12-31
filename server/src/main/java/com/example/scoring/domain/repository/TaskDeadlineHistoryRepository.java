package com.example.scoring.domain.repository;

import com.example.scoring.domain.TaskDeadlineHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TaskDeadlineHistoryRepository extends JpaRepository<TaskDeadlineHistory, Long> {

    List<TaskDeadlineHistory> findByTaskIdOrderByIdAsc(Long taskId);
}
