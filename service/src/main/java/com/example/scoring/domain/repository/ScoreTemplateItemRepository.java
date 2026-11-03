package com.example.scoring.domain.repository;

import com.example.scoring.domain.ScoreTemplateItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ScoreTemplateItemRepository extends JpaRepository<ScoreTemplateItem, Long> {

    List<ScoreTemplateItem> findByTemplateId(Long templateId);
}
