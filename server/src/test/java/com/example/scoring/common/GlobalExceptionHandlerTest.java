package com.example.scoring.common;

import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 全局异常处理器单测：每类异常 → HTTP 状态 + {code,message} 契约。
 * 覆盖 6 个 @ExceptionHandler 分支（business/validation/constraint/denied/404/405/500）。
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("BusinessException：4xx 用自身 code；5xx 兜底 400")
    void businessException() {
        ResponseEntity<ApiResponse<Void>> r = handler.handleBusiness(new BusinessException(400, "参数错误"));
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals(400, r.getBody().code());
        assertEquals("参数错误", r.getBody().message());

        ResponseEntity<ApiResponse<Void>> r5 = handler.handleBusiness(new BusinessException(503, "上游故障"));
        assertEquals(HttpStatus.BAD_REQUEST, r5.getStatusCode());
        assertEquals(503, r5.getBody().code());
    }

    @Test
    @DisplayName("参数校验异常：拼接所有字段错误消息，用；分隔")
    void validationException() throws Exception {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(new Object(), "req");
        binding.addError(new FieldError("req", "username", "请输入账号"));
        binding.addError(new FieldError("req", "password", "密码长度需为 4~20"));
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(
                new org.springframework.core.MethodParameter(
                        GlobalExceptionHandlerTest.class.getDeclaredMethod("dummy"), -1), binding);
        ResponseEntity<ApiResponse<Void>> r = handler.handleValidation(ex);
        assertEquals(HttpStatus.BAD_REQUEST, r.getStatusCode());
        assertEquals("请输入账号；密码长度需为 4~20", r.getBody().message());
    }

    // MethodParameter 需要的占位方法（不会被调用）
    void dummy() {}

    @Test
    @DisplayName("约束违反 / 权限拒绝 / 404 / 405 / 兜底 500")
    void otherExceptions() {
        ResponseEntity<ApiResponse<Void>> c = handler.handleConstraint(
                new ConstraintViolationException("字段不合法", Set.of()));
        assertEquals(HttpStatus.BAD_REQUEST, c.getStatusCode());
        assertEquals("字段不合法", c.getBody().message());

        ResponseEntity<ApiResponse<Void>> d = handler.handleAccessDenied(new AccessDeniedException("no"));
        assertEquals(HttpStatus.FORBIDDEN, d.getStatusCode());
        assertEquals("没有权限执行该操作", d.getBody().message());

        ResponseEntity<ApiResponse<Void>> n = handler.handleNotFound(new NoResourceFoundException(HttpMethod.GET, "/nope"));
        assertEquals(HttpStatus.NOT_FOUND, n.getStatusCode());
        assertEquals("接口不存在：/nope", n.getBody().message());

        ResponseEntity<ApiResponse<Void>> m = handler.handleMethodNotSupported(
                new HttpRequestMethodNotSupportedException("PATCH"));
        assertEquals(HttpStatus.METHOD_NOT_ALLOWED, m.getStatusCode());
        assertEquals("不支持的请求方法：PATCH", m.getBody().message());

        ResponseEntity<ApiResponse<Void>> o = handler.handleOther(new RuntimeException("boom"));
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, o.getStatusCode());
        assertEquals("服务器内部错误", o.getBody().message());
        assertNull(o.getBody().data());
    }
}
