package com.example.scoring.domain.repository;

import com.example.scoring.domain.Score;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ScoreRepository extends JpaRepository<Score, Long> {

    List<Score> findByProjectId(Long projectId);

    List<Score> findByUserId(Long userId);

    List<Score> findByProjectStatus(com.example.scoring.domain.ProjectStatus status);

    Optional<Score> findByProjectIdAndUserId(Long projectId, Long userId);
}
