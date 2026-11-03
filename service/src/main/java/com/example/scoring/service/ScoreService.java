package com.example.scoring.service;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.ProjectTemplateItem;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.ScoreItem;
import com.example.scoring.domain.User;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.AdminScoreItem;
import com.example.scoring.dto.MyDimensionItem;
import com.example.scoring.dto.MyScoreResponse;
import com.example.scoring.dto.MySummary;
import com.example.scoring.dto.ScoreItemRequest;
import com.example.scoring.dto.ScoreView;
import com.example.scoring.dto.UserProjectRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 评分服务：按维度提交/更新打分、我的得分（行 + 累计）、项目评分明细（管理员）。
 * 可见性：F 仅已结束项目公布；评分明细仅本人（我的得分）或管理员（项目结果）可见。
 */
@Service
public class ScoreService {

    private final ScoreRepository scoreRepository;
    private final ScoreItemRepository scoreItemRepository;
    private final ProjectRepository projectRepository;
    private final ProjectTemplateItemRepository projectTemplateItemRepository;
    private final UserRepository userRepository;
    private final ProjectService projectService;

    public ScoreService(ScoreRepository scoreRepository,
                        ScoreItemRepository scoreItemRepository,
                        ProjectRepository projectRepository,
                        ProjectTemplateItemRepository projectTemplateItemRepository,
                        UserRepository userRepository,
                        ProjectService projectService) {
        this.scoreRepository = scoreRepository;
        this.scoreItemRepository = scoreItemRepository;
        this.projectRepository = projectRepository;
        this.projectTemplateItemRepository = projectTemplateItemRepository;
        this.userRepository = userRepository;
        this.projectService = projectService;
    }

    /**
     * 按维度提交/更新打分。仅「评分中」项目；items 必须覆盖项目全部维度。
     * 总分由后端计算（维度分 × 权重），前端只提交明细。
     */
    @Transactional
    public ScoreView submitScore(Long projectId, List<ScoreItemRequest> items, Long userId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(404, "项目不存在"));
        if (project.getStatus() != ProjectStatus.SCORING) {
            throw new BusinessException(409, "当前项目「" + statusText(project.getStatus()) + "」，不可打分");
        }

        double total = projectService.computeWeightedTotal(project, items, "打分");

        Score rec = scoreRepository.findByProjectIdAndUserId(projectId, userId)
                .orElseGet(() -> {
                    Score s = new Score();
                    s.setProject(project);
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new BusinessException(404, "用户不存在"));
                    s.setUser(user);
                    return s;
                });
        rec.setTotalScore(total);
        rec.setUpdatedAt(LocalDateTime.now());
        Score saved = scoreRepository.save(rec);

        // 重建维度明细
        scoreItemRepository.deleteByScoreId(saved.getId());
        Map<Long, Integer> values = new HashMap<>();
        for (ScoreItemRequest item : items) {
            values.put(item.projectTemplateItemId(), item.value());
        }
        for (ProjectTemplateItem d : projectTemplateItemRepository.findByProjectId(projectId)) {
            ScoreItem si = new ScoreItem();
            si.setScore(saved);
            si.setProjectTemplateItem(d);
            si.setValue(values.get(d.getId()));
            scoreItemRepository.save(si);
        }

        return toScoreView(saved);
    }

    /** 某项目的全部评分明细（管理员：项目结果页）。 */
    @Transactional(readOnly = true)
    public List<ScoreView> getScoresOfProject(Long projectId) {
        return scoreRepository.findByProjectId(projectId).stream()
                .map(this::toScoreView)
                .toList();
    }

    /** 当前用户对某项目的评分行（未打分返回 null）。 */
    @Transactional(readOnly = true)
    public UserProjectRow getMyScoreOfProject(Long projectId, Long userId) {
        return scoreRepository.findByProjectIdAndUserId(projectId, userId)
                .map(this::toRow)
                .orElse(null);
    }

    /**
     * “我的得分”：所有我参与的项目行（含已结束 + 评分中）与累计准确度概览。
     * F 仅在项目已结束（FINISHED）后公布。
     */
    @Transactional(readOnly = true)
    public MyScoreResponse getMyScore(Long userId) {
        List<Score> myScores = scoreRepository.findByUserId(userId);
        List<UserProjectRow> rows = new ArrayList<>();
        List<Double> uList = new ArrayList<>();

        for (Score s : myScores) {
            Project p = s.getProject();
            List<Double> projectTotals = scoreRepository.findByProjectId(p.getId()).stream()
                    .map(Score::getTotalScore)
                    .toList();
            Double f = (p.getStatus() == ProjectStatus.FINISHED)
                    ? ScoreCalculator.finalScore(projectTotals)
                    : null;
            Double u = (p.getStatus() == ProjectStatus.FINISHED)
                    ? ScoreCalculator.userAccuracy(s.getTotalScore(), f)
                    : null;
            if (u != null) {
                uList.add(u);
            }
            rows.add(new UserProjectRow(p.getId(), p.getTitle(), p.getStatus(),
                    s.getTotalScore(), myItems(s), f, u));
        }

        MySummary summary = new MySummary(uList.size(), ScoreCalculator.cumulativeAccuracy(uList));
        return new MyScoreResponse(rows, summary);
    }

    private UserProjectRow toRow(Score s) {
        Project p = s.getProject();
        List<Double> projectTotals = scoreRepository.findByProjectId(p.getId()).stream()
                .map(Score::getTotalScore)
                .toList();
        Double f = (p.getStatus() == ProjectStatus.FINISHED)
                ? ScoreCalculator.finalScore(projectTotals)
                : null;
        Double u = (p.getStatus() == ProjectStatus.FINISHED)
                ? ScoreCalculator.userAccuracy(s.getTotalScore(), f)
                : null;
        return new UserProjectRow(p.getId(), p.getTitle(), p.getStatus(),
                s.getTotalScore(), myItems(s), f, u);
    }

    private ScoreView toScoreView(Score s) {
        List<AdminScoreItem> items = scoreItemRepository.findByScoreId(s.getId()).stream()
                .map(i -> new AdminScoreItem(i.getProjectTemplateItem().getDimensionName(), i.getValue()))
                .toList();
        return new ScoreView(s.getProject().getId(), s.getUser().getId(), s.getUser().getName(),
                s.getTotalScore(), items, s.getUpdatedAt());
    }

    private List<MyDimensionItem> myItems(Score s) {
        return scoreItemRepository.findByScoreId(s.getId()).stream()
                .map(i -> new MyDimensionItem(i.getProjectTemplateItem().getDimensionName(), i.getValue()))
                .toList();
    }

    private String statusText(ProjectStatus status) {
        return switch (status) {
            case IMPORTED -> "已导入";
            case IN_REVIEW -> "评测中";
            case PENDING -> "待评分";
            case SCORING -> "评分中";
            case FINISHED -> "已结束";
        };
    }
}
