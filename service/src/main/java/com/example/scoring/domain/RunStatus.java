package com.example.scoring.domain;

/**
 * 沙箱运行状态（与评分状态正交）：
 * NOT_STARTED 未启动 / STARTING 启动中 / RUNNING 运行中 / STOPPED 已停止 / FAILED 启动失败
 */
public enum RunStatus {
    NOT_STARTED,
    STARTING,
    RUNNING,
    STOPPED,
    FAILED
}
