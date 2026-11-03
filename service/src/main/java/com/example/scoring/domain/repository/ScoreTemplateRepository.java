package com.example.scoring.domain.repository;

import com.example.scoring.domain.ScoreTemplate;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ScoreTemplateRepository extends JpaRepository<ScoreTemplate, Long> {

    Optional<ScoreTemplate> findByName(String name);
}
