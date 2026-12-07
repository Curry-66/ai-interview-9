package com.interview.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 业务参数（基线 A5/B1/B4/BR2/D4），全部收口于此，禁止散落硬编码 */
@Data
@Component
@ConfigurationProperties(prefix = "interview")
public class InterviewProperties {
    private Quota quota = new Quota();
    private Session session = new Session();

    @Data
    public static class Quota {
        private int dailySessionLimit = 10;      // A5
    }

    @Data
    public static class Session {
        private int resumeWindowHours = 24;      // B1
        private int dedupWindowSeconds = 10;     // D4
        private int questionCount = 5;           // BR2
        private int maxFollowUp = 2;             // B4
    }
}
