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
 * 全员排名：每个普通用户对已结束项目的 u 列表 + 累计准确度。
 * 排序：累计准确度降序，并列时参与项目数多者靠前。
 */
@Service
public class RankingService {

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ScoreRepository scoreRepository;

    public RankingService(UserRepository userRepository,
                          ProjectRepository projectRepository,
                          ScoreRepository scoreRepository) {
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.scoreRepository = scoreRepository;
    }

    @Transactional(readOnly = true)
    public List<RankingRow> ranking() {
        List<Project> finished = projectRepository.findAll().stream()
                .filter(p -> p.getStatus() == ProjectStatus.FINISHED)
                .toList();

        List<RankingRow> result = new ArrayList<>();
        for (User u : userRepository.findByRole(UserRole.USER)) {
            List<Double> uList = new ArrayList<>();
            for (Project p : finished) {
                scoreRepository.findByProjectIdAndUserId(p.getId(), u.getId())
                        .ifPresent(rec -> {
                            List<Double> projectTotals = scoreRepository
                                    .findByProjectId(p.getId()).stream()
                                    .map(Score::getTotalScore)
                                    .toList();
                            Double f = ScoreCalculator.finalScore(projectTotals);
                            Double accuracy = ScoreCalculator.userAccuracy(rec.getTotalScore(), f);
                            if (accuracy != null) {
                                uList.add(accuracy);
                            }
                        });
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
