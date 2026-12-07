package com.interview.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

public class AuthDto {

    @Data
    public static class RegisterReq {
        @NotBlank @Email
        private String email;
        @NotBlank @Size(min = 8, max = 64)
        private String password;
        @NotBlank @Size(max = 20)
        private String displayName;
    }

    @Data
    public static class LoginReq {
        @NotBlank @Email
        private String email;
        @NotBlank
        private String password;
    }

    @Data
    public static class LoginResp {
        private String token;
        private String role;        // USER / ADMIN
        private String displayName;
    }

    @Data
    public static class MeResp {
        private Long userId;
        private String email;
        private String displayName;
        private String role;
        private String createdAt;      // yyyy-MM-dd HH:mm，个人资料页展示「加入时间」
        private String lastLoginAt;    // 同上，可为 null
    }

    /** 改显示名：邮箱是登录身份，不在资料页改动（避免唯一键与重登混淆） */
    @Data
    public static class UpdateProfileReq {
        @NotBlank(message = "显示名称不能为空")
        @Size(max = 20, message = "显示名称最长 20 个字符")
        private String displayName;
    }

    /** 改密码：必须校验当前密码，成功后其余 token 全部失效（强制各端重新登录） */
    @Data
    public static class ChangePasswordReq {
        @NotBlank(message = "请输入当前密码")
        private String currentPassword;
        @NotBlank(message = "请输入新密码")
        @Size(min = 8, max = 64, message = "新密码长度 8–64 位")
        private String newPassword;
    }
}
