package com.interview.llm;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "interview.llm")
public class LlmProperties {
    /** fake=骨架期假实现；deepseek=DeepSeek（OpenAI 兼容协议） */
    private String provider = "fake";
    private int connectTimeoutMs = 10000;
    private int readTimeoutMs = 30000;      // 对话超时（C1）
    private int reportTimeoutMs = 120000;   // 报告生成超时（C1）
    /** OpenAI 兼容端点，如 https://api.deepseek.com */
    private String baseUrl = "";
    private String model = "";
    /** API Key：生产环境用环境变量 DEEPSEEK_API_KEY 注入，勿提交真实 key 到公共仓库 */
    private String apiKey = "";

    /** 健康检查（C4：发起新面试前探测）——fake 恒可用；真实 Provider 要求 key 已配置 */
    public boolean isAvailable() {
        if ("fake".equals(provider)) return true;
        return apiKey != null && !apiKey.isBlank() && baseUrl != null && !baseUrl.isBlank();
    }
}
