package com.example.scoring.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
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
            // colima/docker-desktop 的端口转发不绑定宿主端口，bind 测试看不见已映射端口；
            // 用 HTTP 探测兜底：已有沙箱在响应的端口直接跳过，否则 docker run 报 125 端口冲突
            if (isOpen(port)) {
                allocated.remove(port);
                continue;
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

    /** 轮询等待端口就绪（应用真正开始响应 HTTP）。 */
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

    /**
     * HTTP 首字节探测而非裸 TCP 连接：容器场景下 docker-proxy 在应用未监听时也会接受连接
     * （裸 connect 恒成功，健康探测形同虚设），必须等到应用返回任意 HTTP 响应字节才算就绪。
     */
    private boolean isOpen(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 1000);
            socket.setSoTimeout(1500);
            socket.getOutputStream().write(
                    "HEAD / HTTP/1.0\r\nHost: localhost\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            return socket.getInputStream().read() != -1; // -1 = 无响应即断开（未就绪）
        } catch (IOException e) {
            return false; // 连接失败 / 读超时（docker-proxy 挂起等待应用）均视为未就绪
        }
    }
}
