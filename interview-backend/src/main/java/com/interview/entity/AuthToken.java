package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 登录凭据（V9）：token 落库，重启不掉线；过期/撤销即删行 */
@Data
@TableName("auth_token")
public class AuthToken {
    /** UUID 字符串，主键 */
    @TableId(type = IdType.INPUT)
    private String token;
    private Long userId;
    private LocalDateTime expiresAt;
    private LocalDateTime createdAt;
}
