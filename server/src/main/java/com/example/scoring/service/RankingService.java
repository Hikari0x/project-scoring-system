package com.example.scoring.service;

import com.example.scoring.algorithm.ScoreCalculator;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.ProjectStatus;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import com.example.scoring.domain.repository.UserRepository;
import com.example.scoring.dto.RankingRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 全员排名：每个学生在「已结束 + 评分中」项目上的 u 列表 + 累计准确度。
 * （评分中项目的 F 实时可见，故 u 也实时参与累计；关闭评分后数值冻结）
 * 排序：累计准确度降序，并列时参与项目数多者靠前。
 */
@Service
public class RankingService {

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ScoreRepository scoreRepository;
    private final ProjectService projectService;

    public RankingService(UserRepository userRepository,
                          ProjectRepository projectRepository,
                          ScoreRepository scoreRepository,
                          ProjectService projectService) {
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.scoreRepository = scoreRepository;
        this.projectService = projectService;
    }

    @Transactional(readOnly = true)
    public List<RankingRow> ranking() {
        List<Project> rankedProjects = projectRepository.findAll().stream()
                .filter(p -> p.getStatus() == ProjectStatus.FINISHED
                        || p.getStatus() == ProjectStatus.SCORING)
                .toList();

        List<RankingRow> result = new ArrayList<>();
        for (User u : userRepository.findByRole(UserRole.STUDENT)) {
            List<Double> uList = new ArrayList<>();
            for (Project p : rankedProjects) {
                var myScore = scoreRepository.findByProjectIdAndUserId(p.getId(), u.getId());
                List<Double> projectTotals = scoreRepository
                        .findByProjectId(p.getId()).stream()
                        .map(Score::getTotalScore)
                        .toList();
                Double f = ScoreCalculator.finalScore(projectTotals);
                if (myScore.isPresent()) {
                    Double accuracy = ScoreCalculator.userAccuracy(myScore.get().getTotalScore(), f);
                    if (accuracy != null) {
                        uList.add(accuracy);
                    }
                } else if (p.getStatus() == ProjectStatus.FINISHED
                        && projectService.eligibleJudgeIds(p).contains(u.getId())) {
                    // v1.27 缺评扣分：已结束项目中我是应评评委但未评分 → u=0，计入累计
                    uList.add(ScoreCalculator.unscoredAccuracy());
                }
            }
            Double acc = ScoreCalculator.cumulativeAccuracy(uList);
            result.add(new RankingRow(u.getId(), u.getName(), uList.size(), acc));
        }

        result.sort(Comparator
                .comparing(RankingRow::accuracy, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(RankingRow::count, Comparator.reverseOrder()));
        return result;
    }
}
