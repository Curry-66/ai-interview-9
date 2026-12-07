package com.interview.config;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.interview.entity.SysUser;
import com.interview.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;

/**
 * 种子管理员（基线 9.2：不开放注册，密码哈希不进 SQL，由启动初始化器创建/校准）。
 * 默认账号 admin@interview.local / admin123（仅本地开发）。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class DataInitializer {

    public static final String ADMIN_EMAIL = "admin@interview.local";
    public static final String ADMIN_INIT_PASSWORD = "admin123";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public ApplicationRunner adminInitializer(SysUserMapper sysUserMapper, PasswordEncoder encoder) {
        return args -> {
            SysUser admin = sysUserMapper.selectOne(new LambdaQueryWrapper<SysUser>()
                    .eq(SysUser::getEmail, ADMIN_EMAIL));
            if (admin == null) {
                admin = new SysUser();
                admin.setEmail(ADMIN_EMAIL);
                admin.setPasswordHash(encoder.encode(ADMIN_INIT_PASSWORD));
                admin.setDisplayName("管理员");
                admin.setRole("ADMIN");
                admin.setCreatedAt(LocalDateTime.now());
                sysUserMapper.insert(admin);
                log.info("seed admin created: {}", ADMIN_EMAIL);
            }
        };
    }
}
