package com.example.scoring.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * 沙箱进程执行器：统一的 bash 进程封装。
 * - 所有命令显式注入后端进程自身的 JAVA_HOME，并把命令里独立的 `java` 换成本 JVM 绝对路径
 *   （绕开 PATH 中的 jenv 等版本管理 shim，保证沙箱与主后端同 JDK）；
 * - 提供"后台启动并重定向日志"与"前台阻塞执行 + 超时"两种模式；
 * - 结束进程时连同子孙进程一起回收（mvn/npm 会派生子进程）。
 */
@Component
public class SandboxProcessRunner {

    private static final Logger log = LoggerFactory.getLogger(SandboxProcessRunner.class);

    /** 后台启动：输出重定向到日志文件，返回进程句柄。 */
    public Process spawn(String command, Path workspace, Path logFile) throws IOException {
        Files.createDirectories(logFile.getParent());
        ProcessBuilder pb = new ProcessBuilder("bash", "-c", resolveJava(command));
        pb.directory(workspace.toFile());
        pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        pb.redirectOutput(logFile.toFile());
        pb.redirectError(logFile.toFile());
        return pb.start();
    }

    /** 前台阻塞执行（依赖安装/打包用），超时或非零退出码抛出 IOException。 */
    public void runBlocking(Path workspace, String command, long timeoutMs)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder("bash", "-c", resolveJava(command));
        pb.directory(workspace.toFile());
        pb.environment().put("JAVA_HOME", System.getProperty("java.home"));
        pb.redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!done) {
            destroyTree(p);
            throw new IOException("命令超时：" + command);
        }
        if (p.exitValue() != 0) {
            throw new IOException("命令执行失败（" + p.exitValue() + "）：" + command);
        }
    }

    /** 结束进程树：先温和 destroy，5 秒不退再强杀。 */
    public void kill(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.descendants().forEach(ProcessHandle::destroy);
            process.destroy();
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                destroyTree(process);
                log.debug("进程 {} 未按时退出，已强制回收", process.pid());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void destroyTree(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }

    /** 把命令中独立的 `java` 调用替换为后端 JVM 的绝对路径 java。 */
    private String resolveJava(String command) {
        String javaBin = System.getProperty("java.home") + "/bin/java";
        return command.replaceAll("(?<=^|[\\s;&|])java(?=\\s)", javaBin);
    }
}
