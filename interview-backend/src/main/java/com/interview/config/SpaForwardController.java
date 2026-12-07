package com.interview.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * SPA 回退：单 jar 部署时前端 history 路由（/positions、/interview/1 等）由后端转发到 index.html。
 * 仅匹配不含点号的 1-3 段路径；/api/** 由各自的字面量映射优先接管，不受影响。
 */
@Controller
public class SpaForwardController {

    @GetMapping({
            "/{p1:[^.]+}",
            "/{p1:[^.]+}/{p2:[^.]+}",
            "/{p1:[^.]+}/{p2:[^.]+}/{p3:[^.]+}"
    })
    public String forward() {
        return "forward:/index.html";
    }
}
