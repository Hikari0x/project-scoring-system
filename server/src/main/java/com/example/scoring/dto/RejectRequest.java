package com.example.scoring.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 审核驳回请求（v1.22）：必须填写原因，学生可见并据此修改后重新提交。
 */
public record RejectRequest(
        @NotBlank(message = "驳回原因不能为空")
        @Size(max = 500, message = "驳回原因不超过 500 字")
        String reason) {
}
