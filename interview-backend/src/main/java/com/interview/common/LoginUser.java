package com.interview.common;

import lombok.AllArgsConstructor;
import lombok.Data;

/** 当前登录人（服务端凭据解析产物；所有业务查询从这里取 userId，绝不信任请求体） */
@Data
@AllArgsConstructor
public class LoginUser {
    private Long userId;
    private String role;   // USER / ADMIN
    private String displayName;
}
