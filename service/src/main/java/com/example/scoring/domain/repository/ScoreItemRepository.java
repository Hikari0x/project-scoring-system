package com.example.scoring.domain.repository;

import com.example.scoring.domain.ScoreItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ScoreItemRepository extends JpaRepository<ScoreItem, Long> {

    List<ScoreItem> findByScoreId(Long scoreId);

    void deleteByScoreId(Long scoreId);
}
