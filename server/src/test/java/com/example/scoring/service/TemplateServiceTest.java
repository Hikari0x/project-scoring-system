package com.example.scoring.service;

import com.example.scoring.domain.ScoreTemplate;
import com.example.scoring.domain.ScoreTemplateItem;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.dto.TemplateView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 模板服务单测：list() 把模板 + 维度装配为 TemplateView（含权重）。
 */
class TemplateServiceTest {

    private final ScoreTemplateRepository templateRepository = mock(ScoreTemplateRepository.class);
    private final ScoreTemplateItemRepository itemRepository = mock(ScoreTemplateItemRepository.class);
    private final TemplateService service = new TemplateService(templateRepository, itemRepository);

    @Test
    @DisplayName("list：多模板各自装配维度，字段与顺序无误")
    void listAssemblesViews() {
        ScoreTemplate t1 = new ScoreTemplate();
        t1.setId(1L);
        t1.setName("Web 默认模板");
        ScoreTemplate t2 = new ScoreTemplate();
        t2.setId(2L);
        t2.setName("移动端模板");

        when(templateRepository.findAll()).thenReturn(List.of(t1, t2));
        when(itemRepository.findByTemplateId(1L)).thenReturn(List.of(
                item(11L, "功能", 30), item(12L, "界面", 20)));
        when(itemRepository.findByTemplateId(2L)).thenReturn(List.of(
                item(21L, "交互", 50)));

        List<TemplateView> views = service.list();

        assertEquals(2, views.size());
        assertEquals("Web 默认模板", views.get(0).name());
        assertEquals(2, views.get(0).items().size());
        assertEquals("功能", views.get(0).items().get(0).dimensionName());
        assertEquals(30, views.get(0).items().get(0).weight());
        assertEquals("界面", views.get(0).items().get(1).dimensionName());
        assertEquals("移动端模板", views.get(1).name());
        assertEquals(1, views.get(1).items().size());
        assertEquals("交互", views.get(1).items().get(0).dimensionName());
    }

    @Test
    @DisplayName("list：无模板时返回空列表")
    void listEmpty() {
        when(templateRepository.findAll()).thenReturn(List.of());
        assertTrue(service.list().isEmpty());
    }

    private ScoreTemplateItem item(long id, String name, int weight) {
        ScoreTemplateItem i = new ScoreTemplateItem();
        i.setId(id);
        i.setDimensionName(name);
        i.setWeight(weight);
        return i;
    }
}
