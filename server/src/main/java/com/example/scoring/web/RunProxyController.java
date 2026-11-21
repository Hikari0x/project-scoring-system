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

    // authorization 必须剥离：沙箱里跑的是学生导入的任意代码，透传会把教师/学生 JWT
    // 泄漏给被测项目（记录请求头即可窃取令牌提权）。cookie 不剥离——沙箱自身的登录态依赖它。
    private static final Set<String> SKIP_REQUEST_HEADERS = Set.of(
            "host", "connection", "content-length", "accept-encoding", "content-encoding", "transfer-encoding",
            "authorization");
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
            // 直接写状态与响应体：不能用 sendError（会触发 ERROR 二次分发，被安全链拦截成 401）
            response.setStatus(409);
            response.setContentType("application/json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write("{\"code\":409,\"message\":\"项目沙箱未运行，请先启动\",\"data\":null}");
            return;
        }
        // 上报访问：空闲回收据此滑动计时窗口，活跃使用的沙箱不会被自动回收
        runEnvService.touch(id);

        String prefix = "/api/projects/" + id + "/run";
        String uri = request.getRequestURI();
        String path = uri.startsWith(prefix) ? uri.substring(prefix.length()) : "/";
        // 剥掉 Tomcat 会话改写后缀 ;jsessionid=XXX：沙箱安全链（如 /login）匹配不了带分号的路径会误返回 401，
        // 且外部浏览器重定向到该后缀也无意义（沙箱会自行种 Cookie）。
        path = stripJSessionId(path);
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
                // 重定向 Location 重写：浏览器经代理访问，任何跳转都必须回到代理前缀内，
                // 否则（绝对地址 127.0.0.1:{port}/… 或相对 /login）会跳出沙箱代理、落到评分系统自身域名
                if ("Location".equalsIgnoreCase(name)) {
                    value = rewriteLocation(value, prefix);
                }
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

    /**
     * 把被测项目的重定向目标重写回代理前缀：
     * - 绝对地址 http://127.0.0.1:{port}/path → {prefix}/path（外网浏览器无法直连沙箱端口）
     * - 相对地址 /path → {prefix}/path
     */
    private String rewriteLocation(String location, String prefix) {
        if (location == null || location.isBlank()) {
            return location;
        }
        String path;
        try {
            URL u = new URL(location);
            path = u.getPath() + (u.getQuery() == null ? "" : "?" + u.getQuery());
        } catch (Exception e) {
            // 相对地址：直接截取 ? 之前路径
            int q = location.indexOf('?');
            path = (q >= 0 ? location.substring(0, q) : location)
                    + (q >= 0 ? location.substring(q) : "");
        }
        if (!path.startsWith("/")) {
            path = "/" + path;
        }
        return prefix + stripJSessionId(path);
    }

    /**
     * 剥除 Tomcat 的会话 URL 改写后缀（;jsessionid=…，无 Cookie 客户端时重定向会携带），
     * 避免带分号的路径被任一端的 Spring Security AntPath/PathPattern 匹配失败而误判 401。
     */
    private String stripJSessionId(String path) {
        if (path == null) {
            return null;
        }
        return path.replaceAll(";jsessionid=[^;/?#]*", "");
    }

    private boolean hasBody(String method) {
        return method.equalsIgnoreCase("POST")
                || method.equalsIgnoreCase("PUT")
                || method.equalsIgnoreCase("PATCH")
                || method.equalsIgnoreCase("DELETE");
    }
}
