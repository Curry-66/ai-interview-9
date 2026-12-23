package com.interview.auth;

import com.interview.common.BizException;
import com.interview.common.LoginContext;
import com.interview.common.LoginUser;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final LoginRateLimiter rateLimiter;

    @PostMapping("/register")
    public AuthDto.LoginResp register(@Valid @RequestBody AuthDto.RegisterReq req, jakarta.servlet.http.HttpServletRequest http) {
        String key = LoginRateLimiter.keyOf(http.getRemoteAddr(), req.getEmail());
        rateLimiter.checkAndRecord(key);
        AuthDto.LoginResp resp = authService.register(req);
        rateLimiter.clear(key);
        return resp;
    }

    @PostMapping("/login")
    public AuthDto.LoginResp login(@Valid @RequestBody AuthDto.LoginReq req, jakarta.servlet.http.HttpServletRequest http) {
        String key = LoginRateLimiter.keyOf(http.getRemoteAddr(), req.getEmail());
        rateLimiter.checkAndRecord(key);
        AuthDto.LoginResp resp = authService.login(req);
        rateLimiter.clear(key);
        return resp;
    }

    @PostMapping("/logout")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void logout(@RequestHeader("Authorization") String authorization) {
        authService.logout(extractToken(authorization));
    }

    /** 注销账号（软删）：需登录态，成功后全部 token 失效，前端清本地会话回登录页 */
    @PostMapping("/deactivate")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void deactivate(@RequestHeader("Authorization") String authorization) {
        authService.deactivate(LoginContext.get(), extractToken(authorization));
    }

    @GetMapping("/me")
    public AuthDto.MeResp me() {
        return authService.me(LoginContext.get());
    }

    /** 改显示名（个人资料页）。email 是登录身份，不在此改动 */
    @PutMapping("/me")
    public AuthDto.MeResp updateProfile(@Valid @RequestBody AuthDto.UpdateProfileReq req) {
        return authService.updateProfile(LoginContext.get(), req);
    }

    /** 改密码：成功后该用户全部 token 失效，前端需清会话回登录页 */
    @PutMapping("/me/password")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody AuthDto.ChangePasswordReq req) {
        authService.changePassword(LoginContext.get(), req);
    }

    static String extractToken(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throw BizException.unauthorized("未登录或凭据缺失");
        }
        return authorization.substring(7).trim();
    }
}
