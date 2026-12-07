package com.interview.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_user")
public class SysUser {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String email;
    private String passwordHash;
    private String displayName;
    private String role;            // USER / ADMIN
    private Integer deleted;        // 0=正常 1=已注销（软删，V4）
    private LocalDateTime createdAt;
    private LocalDateTime lastLoginAt;
}
