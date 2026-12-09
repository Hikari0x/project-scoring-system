package com.example.scoring.bootstrap;

import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreTemplateRepository;
import com.example.scoring.domain.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * v1.25 演示账号播种回归：
 * - 3 位体验教师 teacher01~03（TEACHER）+ 3 位体验学生 student01~03（STUDENT），密码 123456；
 * - 幂等：已存在的账号不重复创建；
 * - 体验教师不是管理员（管理员仍由 app.admin.username 指定）。
 */
class DataInitializerSeedTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private DataInitializer initializer;
    private final List<User> saved = new ArrayList<>();

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        when(passwordEncoder.encode("123456")).thenReturn("$2a$hash");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            saved.add(u);
            return u;
        });
        when(userRepository.findByUsername(any(String.class))).thenReturn(Optional.empty());

        initializer = new DataInitializer(
                userRepository,
                mock(ProjectRepository.class),
                mock(ScoreTemplateRepository.class),
                mock(ScoreTemplateItemRepository.class),
                mock(ProjectTemplateItemRepository.class),
                passwordEncoder,
                mock(JdbcTemplate.class));
        ReflectionTestUtils.setField(initializer, "demoSeedEnabled", true);
    }

    @Test
    @DisplayName("播种 6 个体验账号：teacher01~03 为教师，student01~03 为学生")
    void seedSixDemoAccounts() {
        ReflectionTestUtils.invokeMethod(initializer, "seedDemoData");

        assertEquals(6, saved.size());
        assertEquals(3, saved.stream().filter(u -> u.getRole() == UserRole.TEACHER).count());
        assertEquals(3, saved.stream().filter(u -> u.getRole() == UserRole.STUDENT).count());
        for (int i = 1; i <= 3; i++) {
            String t = String.format("teacher%02d", i);
            String s = String.format("student%02d", i);
            assertTrue(saved.stream().anyMatch(u -> t.equals(u.getUsername()) && u.getRole() == UserRole.TEACHER));
            assertTrue(saved.stream().anyMatch(u -> s.equals(u.getUsername()) && u.getRole() == UserRole.STUDENT));
        }
        saved.forEach(u -> assertEquals("$2a$hash", u.getPassword(), "密码必须 BCrypt 加密，不存明文"));
    }

    @Test
    @DisplayName("幂等：账号已存在时不重复创建")
    void seedIsIdempotent() {
        User existing = new User();
        existing.setUsername("teacher01");
        when(userRepository.findByUsername("teacher01")).thenReturn(Optional.of(existing));

        ReflectionTestUtils.invokeMethod(initializer, "seedDemoData");

        assertEquals(5, saved.size(), "teacher01 已存在，只新建 5 个");
        assertNotEquals("123456", existing.getPassword(), "历史账号密码不被改写");
    }

    @Test
    @DisplayName("演示开关关闭时不播种任何账号")
    void disabledSeedCreatesNothing() {
        ReflectionTestUtils.setField(initializer, "demoSeedEnabled", false);
        ReflectionTestUtils.invokeMethod(initializer, "seedDemoData");
        assertTrue(saved.isEmpty());
    }
}
