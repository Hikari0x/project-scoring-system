package com.example.scoring.domain.repository;

import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.Task;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProjectRepository extends JpaRepository<Project, Long> {

    List<Project> findByStatus(ProjectStatus status);

    List<Project> findByRunStatus(RunStatus runStatus);

    List<Project> findByTaskIdOrderByIdAsc(Long taskId);

    List<Project> findByTaskIdAndStatus(Long taskId, ProjectStatus status);

    List<Project> findByTaskIdAndPublisherIdOrderByIdAsc(Long taskId, Long publisherId);

    long countByTaskId(Long taskId);

    long countByTaskIdAndPublisherId(Long taskId, Long publisherId);

    List<Project> findByTask(Task task);
}
