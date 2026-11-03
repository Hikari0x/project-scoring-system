package com.example.scoring.web;

import com.example.scoring.common.ApiResponse;
import com.example.scoring.dto.TemplateView;
import com.example.scoring.service.TemplateService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 评分模板接口：打分维度与权重（打分表单渲染用）。
 */
@RestController
public class TemplateController {

    private final TemplateService templateService;

    public TemplateController(TemplateService templateService) {
        this.templateService = templateService;
    }

    @GetMapping("/api/templates")
    public ApiResponse<List<TemplateView>> list() {
        return ApiResponse.ok(templateService.list());
    }
}
