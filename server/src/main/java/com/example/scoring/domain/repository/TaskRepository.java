package com.example.scoring.domain.repository;

import com.example.scoring.domain.Task;
import com.example.scoring.domain.TaskStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TaskRepository extends JpaRepository<Task, Long> {

    List<Task> findByStatus(TaskStatus status);

    List<Task> findByStatusIn(Collection<TaskStatus> statuses);

    List<Task> findAllByOrderByIdAsc();

    List<Task> findByPublisherIdOrderByIdAsc(Long publisherId);
}
