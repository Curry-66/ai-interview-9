package com.interview.config;

import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Configuration;

/**
 * 只读缓存开关：岗位列表与知识库列表走 Caffeine（本地进程内，60 秒过期）。
 * 管理端写操作通过 @CacheEvict 主动失效，保证「只影响未来会话」的语义不被缓存破坏。
 */
@Configuration
@EnableCaching
public class CacheConfig {
}
