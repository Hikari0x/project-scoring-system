package com.example.scoring.service;

import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.dto.TemplateItemView;
import com.example.scoring.dto.TemplateView;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 评分模板服务：模板列表（含维度与默认权重）。
 */
@Service
public class TemplateService {

    private final ScoreTemplateRepository templateRepository;
    private final ScoreTemplateItemRepository templateItemRepository;

    public TemplateService(ScoreTemplateRepository templateRepository,
                           ScoreTemplateItemRepository templateItemRepository) {
        this.templateRepository = templateRepository;
        this.templateItemRepository = templateItemRepository;
    }

    @Transactional(readOnly = true)
    public List<TemplateView> list() {
        return templateRepository.findAll().stream()
                .map(this::toView)
                .toList();
    }

    private TemplateView toView(ScoreTemplate t) {
        List<TemplateItemView> items = templateItemRepository.findByTemplateId(t.getId()).stream()
                .map(i -> new TemplateItemView(i.getId(), i.getDimensionName(), i.getWeight()))
                .toList();
        return new TemplateView(t.getId(), t.getName(), items);
    }
}
