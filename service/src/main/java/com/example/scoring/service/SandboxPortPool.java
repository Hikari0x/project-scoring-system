package com.example.scoring.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;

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

    /** 在区间内找一个当前可绑定的端口。 */
    public int allocate() throws IOException {
        for (int port = portMin; port <= portMax; port++) {
            try (ServerSocket ss = new ServerSocket(port)) {
                return port;
            } catch (IOException ignored) {
                // 端口被占用，继续
            }
        }
        throw new IOException("无可用沙箱端口（" + portMin + "~" + portMax + "）");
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
