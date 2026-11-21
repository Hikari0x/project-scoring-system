package com.example.scoring.domain.repository;

import com.example.scoring.domain.ProjectTemplateItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProjectTemplateItemRepository extends JpaRepository<ProjectTemplateItem, Long> {

    List<ProjectTemplateItem> findByProjectId(Long projectId);

    void deleteByProjectId(Long projectId);
}
