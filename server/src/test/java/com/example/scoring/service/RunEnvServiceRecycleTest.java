package com.example.scoring.service;

import com.example.scoring.domain.Project;
import com.example.scoring.domain.RunStatus;
import com.example.scoring.domain.repository.ProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 空闲容器自动回收（v1.13）单测：Mockito 隔离仓储/容器/端口池，
 * 覆盖空闲超时回收、活跃保活、硬上限回收、僵尸纠正、touch 滑窗五条路径。
 * 时间基线通过反射注入 activeSince / lastAccessAt / portOwners 三个内部 Map，
 * 避免单测依赖真实 Docker 与真实时钟等待。
 */
class RunEnvServiceRecycleTest {

    private static final long MIN = 60_000L;

    private ProjectRepository projectRepository;
    private DockerContainerRunner containerRunner;
    private SandboxPortPool portPool;
    private RunEnvService service;

    private ConcurrentHashMap<Long, Long> activeSince;
    private ConcurrentHashMap<Long, Long> lastAccessAt;
    private ConcurrentHashMap<Integer, Long> portOwners;

    @TempDir
    Path tempDir;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        projectRepository = mock(ProjectRepository.class);
        containerRunner = mock(DockerContainerRunner.class);
        portPool = mock(SandboxPortPool.class);
        service = new RunEnvService(projectRepository, null, null, containerRunner, null, portPool);
        ReflectionTestUtils.setField(service, "idleRecycleEnabled", true);
        ReflectionTestUtils.setField(service, "idleTimeoutMin", 30);
        ReflectionTestUtils.setField(service, "maxRuntimeMin", 240);
        ReflectionTestUtils.setField(service, "dataDir", tempDir.toString());
        activeSince = (ConcurrentHashMap<Long, Long>) ReflectionTestUtils.getField(service, "activeSince");
        lastAccessAt = (ConcurrentHashMap<Long, Long>) ReflectionTestUtils.getField(service, "lastAccessAt");
        portOwners = (ConcurrentHashMap<Integer, Long>) ReflectionTestUtils.getField(service, "portOwners");
    }

    private Project runningProject(long id, int port) {
        Project p = new Project();
        p.setId(id);
        p.setRunStatus(RunStatus.RUNNING);
        p.setRunPort(port);
        return p;
    }

    /** 注入计时基线：startedMinutesAgo 前启动、accessedMinutesAgo 前最后访问 */
    private void givenTimeline(long projectId, long startedMinutesAgo, long accessedMinutesAgo) {
        long now = System.currentTimeMillis();
        activeSince.put(projectId, now - startedMinutesAgo * MIN);
        lastAccessAt.put(projectId, now - accessedMinutesAgo * MIN);
        portOwners.put(18000, projectId);
    }

    @Test
    @DisplayName("空闲超时回收：40 分钟无访问 → STOPPED + 容器删除 + 端口释放")
    void recycle_idleTimeout() {
        Project p = runningProject(1L, 18000);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));
        when(containerRunner.containerRunning(1L)).thenReturn(true);
        givenTimeline(1L, 45, 40);

        service.recycleIdleContainers();

        ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
        verify(projectRepository).save(saved.capture());
        assertEquals(RunStatus.STOPPED, saved.getValue().getRunStatus());
        assertNull(saved.getValue().getRunPort());
        verify(containerRunner).removeContainerQuietly(1L);
        verify(portPool).release(18000);
        assertFalse(activeSince.containsKey(1L));
        assertFalse(lastAccessAt.containsKey(1L));
    }

    @Test
    @DisplayName("活跃保活：持续有代理访问（10 分钟前 touch）→ 不回收")
    void keepAlive_recentAccess() {
        Project p = runningProject(2L, 18000);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));
        when(containerRunner.containerRunning(2L)).thenReturn(true);
        givenTimeline(2L, 100, 10);

        service.recycleIdleContainers();

        verify(containerRunner, never()).removeContainerQuietly(any());
        verify(portPool, never()).release(anyInt());
        verify(projectRepository, never()).save(any());
    }

    @Test
    @DisplayName("硬上限回收：即使刚访问，连续运行超过 max-runtime 也回收，保证端口段最终可用")
    void recycle_maxRuntime() {
        Project p = runningProject(3L, 18000);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));
        when(containerRunner.containerRunning(3L)).thenReturn(true);
        givenTimeline(3L, 250, 1);

        service.recycleIdleContainers();

        ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
        verify(projectRepository).save(saved.capture());
        assertEquals(RunStatus.STOPPED, saved.getValue().getRunStatus());
        verify(containerRunner).removeContainerQuietly(3L);
        verify(portPool).release(18000);
    }

    @Test
    @DisplayName("僵尸纠正：DB 为 RUNNING 但容器已不存在 → 重置 NOT_STARTED 并释放端口")
    void sweep_zombieRunning() {
        Project p = runningProject(4L, 18000);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));
        when(containerRunner.containerRunning(4L)).thenReturn(false);
        givenTimeline(4L, 5, 5);

        service.recycleIdleContainers();

        ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
        verify(projectRepository).save(saved.capture());
        assertEquals(RunStatus.NOT_STARTED, saved.getValue().getRunStatus());
        assertNull(saved.getValue().getRunPort());
        verify(portPool).release(18000);
    }

    @Test
    @DisplayName("重启遗留：本进程无计时基线的 RUNNING 容器 → 记录基线本轮不回收（给满空闲窗口）")
    void sweep_noBaseline_skipThisRound() {
        Project p = runningProject(5L, 18000);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));
        when(containerRunner.containerRunning(5L)).thenReturn(true);

        service.recycleIdleContainers();

        verify(containerRunner, never()).removeContainerQuietly(any());
        assertTrue(activeSince.containsKey(5L));
        assertTrue(lastAccessAt.containsKey(5L));
    }

    @Test
    @DisplayName("touch 滑窗：代理访问更新 lastAccessAt，未跟踪的项目 touch 无副作用")
    void touch_updatesWindow() {
        givenTimeline(6L, 60, 25);
        service.touch(6L);
        long idle = System.currentTimeMillis() - lastAccessAt.get(6L);
        assertTrue(idle < 5_000L, "touch 后最近访问应接近当前时间");
        int before = lastAccessAt.size();
        service.touch(999L);
        assertEquals(before, lastAccessAt.size(), "未跟踪项目不应新增条目");
    }

    @Test
    @DisplayName("开关关闭：idle-recycle-enabled=false 时不做任何回收")
    void sweep_disabled() {
        ReflectionTestUtils.setField(service, "idleRecycleEnabled", false);
        Project p = runningProject(7L, 18000);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));

        service.recycleIdleContainers();

        verify(containerRunner, never()).containerRunning(any());
        verify(projectRepository, never()).save(any());
    }

    @Test
    @DisplayName("端口归属保护：回收只释放本项目名下端口（portOwners 校验），他人端口不动")
    void recycle_respectsPortOwnership() {
        Project p = runningProject(8L, 18001);
        when(projectRepository.findByRunStatus(RunStatus.RUNNING)).thenReturn(List.of(p));
        when(containerRunner.containerRunning(8L)).thenReturn(true);
        // 18001 归属其他项目（9L）：本项目的 portOwners 记录缺失，回收时不得误释放
        long now = System.currentTimeMillis();
        activeSince.put(8L, now - 60 * MIN);
        lastAccessAt.put(8L, now - 45 * MIN);

        service.recycleIdleContainers();

        ArgumentCaptor<Project> saved = ArgumentCaptor.forClass(Project.class);
        verify(projectRepository).save(saved.capture());
        assertEquals(RunStatus.STOPPED, saved.getValue().getRunStatus());
        verify(portPool, never()).release(eq(18001));
        verify(containerRunner).removeContainerQuietly(8L);
    }
}
