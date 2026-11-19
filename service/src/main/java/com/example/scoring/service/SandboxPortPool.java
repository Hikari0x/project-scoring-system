package com.example.scoring.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 沙箱端口池：在 [port-min, port-max] 区间内分配空闲端口，并做启动后的端口健康探测。
 * 只负责"端口"这一件事，与进程生命周期无关。
 */
@Component
public class SandboxPortPool {

    @Value("${app.run.port-min:18000}")
    private int portMin;

    @Value("${app.run.port-max:18100}")
    private int portMax;

    /** 本服务已分配未释放的端口：单纯"bind 后立刻关闭再返回"存在 TOCTOU 竞态（两请求拿到同一端口），加集合去重 */
    private final Set<Integer> allocated = ConcurrentHashMap.newKeySet();

    /** 在区间内找一个当前可绑定且未分配的端口。 */
    public int allocate() throws IOException {
        for (int port = portMin; port <= portMax; port++) {
            if (!allocated.add(port)) {
                continue; // 已被本服务分配给其他沙箱
            }
            try (ServerSocket ss = new ServerSocket(port)) {
                return port;
            } catch (IOException e) {
                allocated.remove(port); // 被外部进程占用，回收标记后继续找
            }
        }
        throw new IOException("无可用沙箱端口（" + portMin + "~" + portMax + "）");
    }

    /** 释放端口：沙箱停止或启动失败时调用，否则端口被永久占用直到重启。 */
    public void release(int port) {
        if (port > 0) {
            allocated.remove(port);
        }
    }

    /** 轮询等待端口开放（= 沙箱进程真正起来了）。 */
    public boolean waitUntilOpen(int port, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (isOpen(port)) {
                return true;
            }
            Thread.sleep(1000);
        }
        return false;
    }

    private boolean isOpen(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
