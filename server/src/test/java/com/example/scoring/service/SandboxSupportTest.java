package com.example.scoring.service;

import com.example.scoring.common.BusinessException;
import com.example.scoring.domain.Project;
import com.example.scoring.domain.Score;
import com.example.scoring.domain.repository.ProjectRepository;
import com.example.scoring.domain.repository.ProjectTemplateItemRepository;
import com.example.scoring.domain.repository.ScoreItemRepository;
import com.example.scoring.domain.repository.ScoreRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 沙箱支撑组件单测：端口池分配/释放/探测、项目删除编排、Dockerfile 辅助。
 * 不依赖真实 Docker——Docker 相关依赖用 Mockito 隔离，端口用真实 ServerSocket。
 */
class SandboxSupportTest {

    @TempDir
    Path tempDir;

    // ---- 端口池 ----

    @Test
    @DisplayName("端口池：分配独占、释放后可重用、超出区间报错")
    void portPoolAllocateRelease() throws Exception {
        SandboxPortPool pool = new SandboxPortPool();
        int p1 = freePort();
        ReflectionTestUtils.setField(pool, "portMin", p1);
        ReflectionTestUtils.setField(pool, "portMax", p1 + 1);

        int a = pool.allocate();
        assertTrue(a == p1 || a == p1 + 1);
        int b = pool.allocate();
        assertTrue(b == p1 || b == p1 + 1);
        assertTrue(a != b, "同一区间内两次分配不得重复");
        assertThrows(IOException.class, pool::allocate); // 区间耗尽

        pool.release(a);
        assertEquals(a, pool.allocate()); // 释放后可重用
    }

    @Test
    @DisplayName("端口池：release 对无效端口无副作用")
    void portPoolReleaseInvalid() {
        SandboxPortPool pool = new SandboxPortPool();
        pool.release(0);
        pool.release(-1);
    }

    @Test
    @DisplayName("端口池：waitUntilOpen 对无监听端口在超时后返回 false")
    void portPoolWaitTimeout() throws Exception {
        SandboxPortPool pool = new SandboxPortPool();
        int port = freePort();
        assertFalse(pool.waitUntilOpen(port, 200));
    }

    @Test
    @DisplayName("端口池：waitUntilOpen 对有响应的 HTTP 端口返回 true")
    void portPoolWaitOpen() throws Exception {
        try (ServerSocket ss = new ServerSocket(0)) {
            ss.setReuseAddress(true);
            Thread responder = new Thread(() -> {
                try (var s = ss.accept()) {
                    s.getInputStream().read(new byte[64]);
                    s.getOutputStream().write("HTTP/1.0 200 OK\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    s.getOutputStream().flush();
                } catch (IOException ignored) {}
            });
            responder.start();
            SandboxPortPool pool = new SandboxPortPool();
            assertTrue(pool.waitUntilOpen(ss.getLocalPort(), 3000));
            responder.join(3000);
        }
    }

    private int freePort() throws IOException {
        try (ServerSocket ss = new ServerSocket(0)) { return ss.getLocalPort(); }
    }

    // ---- Dockerfile 辅助 ----

    @Test
    @DisplayName("isPythonProject：各类标志文件 + 根目录 .py 入口均识别")
    void isPythonProject() throws Exception {
        DockerfileGenerator g = new DockerfileGenerator();
        Path base = Files.createDirectories(tempDir.resolve("pybase"));
        assertFalse(g.isPythonProject(base));
        for (String marker : List.of("requirements.txt", "pyproject.toml", "setup.py", "Pipfile", "poetry.lock")) {
            Path d = Files.createDirectories(tempDir.resolve("m" + marker));
            Files.writeString(d.resolve(marker), "");
            assertTrue(g.isPythonProject(d), marker);
        }
        Path py = Files.createDirectories(tempDir.resolve("pyscript"));
        Files.writeString(py.resolve("main.py"), "print(1)");
        assertTrue(g.isPythonProject(py));
    }

    @Test
    @DisplayName("ensureDockerignore：不存在则写入，已存在不覆盖")
    void ensureDockerignore() throws Exception {
        DockerfileGenerator g = new DockerfileGenerator();
        Path ws = Files.createDirectories(tempDir.resolve("ignore"));
        g.ensureDockerignore(ws);
        assertTrue(Files.exists(ws.resolve(".dockerignore")));
        Files.writeString(ws.resolve(".dockerignore"), "CUSTOM");
        g.ensureDockerignore(ws);
        assertEquals("CUSTOM", Files.readString(ws.resolve(".dockerignore")));
    }

    // ---- 项目删除编排 ----

    @Test
    @DisplayName("deleteProject：级联删除评分/维度/项目 + 容器镜像清理")
    void deleteProjectCascades() throws Exception {
        ProjectRepository projectRepository = mock(ProjectRepository.class);
        ScoreRepository scoreRepository = mock(ScoreRepository.class);
        ScoreItemRepository scoreItemRepository = mock(ScoreItemRepository.class);
        ProjectTemplateItemRepository itemRepository = mock(ProjectTemplateItemRepository.class);
        DockerContainerRunner runner = mock(DockerContainerRunner.class);
        ProjectCleanupService svc = new ProjectCleanupService(
                projectRepository, scoreRepository, scoreItemRepository, itemRepository, runner, mock(TaskService.class));
        ReflectionTestUtils.setField(svc, "dataDir", tempDir.toString());

        Project p = new Project();
        p.setId(9L);
        when(projectRepository.findById(9L)).thenReturn(Optional.of(p));
        Score s1 = new Score(); s1.setId(11L);
        Score s2 = new Score(); s2.setId(12L);
        when(scoreRepository.findByProjectId(9L)).thenReturn(List.of(s1, s2));

        svc.deleteProject(9L);

        verify(scoreItemRepository).deleteByScoreId(11L);
        verify(scoreItemRepository).deleteByScoreId(12L);
        verify(scoreRepository).deleteAll(List.of(s1, s2));
        verify(itemRepository).deleteByProjectId(9L);
        verify(projectRepository).delete(p);
        verify(runner).removeContainerQuietly(9L);
        verify(runner).removeImageQuietly(9L);
    }

    @Test
    @DisplayName("deleteProject：内置项目 403；不存在 404")
    void deleteProjectGuards() {
        ProjectRepository projectRepository = mock(ProjectRepository.class);
        ProjectCleanupService svc = new ProjectCleanupService(projectRepository,
                mock(ScoreRepository.class), mock(ScoreItemRepository.class),
                mock(ProjectTemplateItemRepository.class), mock(DockerContainerRunner.class), mock(TaskService.class));

        assertEquals(404, assertThrows(BusinessException.class,
                () -> svc.deleteProject(1L)).getCode());
        Project builtin = new Project();
        builtin.setId(2L);
        builtin.setBuiltin(true);
        when(projectRepository.findById(2L)).thenReturn(Optional.of(builtin));
        assertEquals(403, assertThrows(BusinessException.class,
                () -> svc.deleteProject(2L)).getCode());
        verify(projectRepository, never()).delete(any());
    }
}
