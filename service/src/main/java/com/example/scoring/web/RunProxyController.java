package com.example.scoring.web;

import com.example.scoring.service.RunEnvService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.Set;

/**
 * 沙箱反向代理：/api/projects/{id}/run/** → http://127.0.0.1:{port}/**
 * 浏览器新窗口（无 JWT 头）直接访问，故本路径放行（仅当项目处于 RUNNING 才转发）。
 * 说明：仅支持 HTTP(S) 透传，WebSocket 留待后续迭代。
 */
@RestController
public class RunProxyController {

    private static final Set<String> SKIP_REQUEST_HEADERS = Set.of(
            "host", "connection", "content-length", "accept-encoding", "content-encoding", "transfer-encoding");
    private static final Set<String> SKIP_RESPONSE_HEADERS = Set.of(
            "connection", "content-length", "transfer-encoding");

    private final RunEnvService runEnvService;

    public RunProxyController(RunEnvService runEnvService) {
        this.runEnvService = runEnvService;
    }

    @RequestMapping("/api/projects/{id}/run/**")
    public void proxy(@PathVariable Long id,
                      HttpServletRequest request,
                      HttpServletResponse response) throws IOException {
        Integer port = runEnvService.runningPort(id);
        if (port == null) {
            response.sendError(409, "项目沙箱未运行，请先启动");
            return;
        }

        String prefix = "/api/projects/" + id + "/run";
        String uri = request.getRequestURI();
        String path = uri.startsWith(prefix) ? uri.substring(prefix.length()) : "/";
        String query = request.getQueryString();
        String target = "http://127.0.0.1:" + port + path + (query != null ? "?" + query : "");

        HttpURLConnection conn = (HttpURLConnection) new URL(target).openConnection();
        conn.setRequestMethod(request.getMethod());
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(false);

        Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames.hasMoreElements()) {
            String name = headerNames.nextElement();
            if (!SKIP_REQUEST_HEADERS.contains(name.toLowerCase())) {
                Enumeration<String> values = request.getHeaders(name);
                while (values.hasMoreElements()) {
                    conn.addRequestProperty(name, values.nextElement());
                }
            }
        }

        if (hasBody(request.getMethod())) {
            conn.setDoOutput(true);
            request.getInputStream().transferTo(conn.getOutputStream());
        }

        int status = conn.getResponseCode();
        response.setStatus(status);
        for (java.util.Map.Entry<String, java.util.List<String>> entry : conn.getHeaderFields().entrySet()) {
            String name = entry.getKey();
            if (name == null || SKIP_RESPONSE_HEADERS.contains(name.toLowerCase())) {
                continue;
            }
            for (String value : entry.getValue()) {
                response.addHeader(name, value);
            }
        }

        try (InputStream in = (status >= 400) ? conn.getErrorStream() : conn.getInputStream()) {
            if (in != null) {
                in.transferTo(response.getOutputStream());
            }
        }
        response.flushBuffer();
        conn.disconnect();
    }

    private boolean hasBody(String method) {
        return method.equalsIgnoreCase("POST")
                || method.equalsIgnoreCase("PUT")
                || method.equalsIgnoreCase("PATCH")
                || method.equalsIgnoreCase("DELETE");
    }
}
