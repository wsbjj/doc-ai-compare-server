package fun.bujj.docaicompareserver.controller;

import cn.dev33.satoken.stp.StpUtil;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.config.CasProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 简单认证接口：
 * - /auth/me：前端用来判断是否已登录，如果未登录则返回 casLoginUrl
 * - /auth/logout：退出当前系统，并返回 casLogoutUrl 给前端跳转 CAS 退出
 */
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final CasProperties casProperties;

    @GetMapping("/me")
    public Result<Map<String, Object>> me() {
        Map<String, Object> data = new HashMap<>();
        if (StpUtil.isLogin()) {
            data.put("loggedIn", true);
            // 这里简单返回 loginId，后续可以替换为你实际的用户信息
            Map<String, Object> user = new HashMap<>();
            user.put("id", StpUtil.getLoginId());
            data.put("user", user);
            return Result.success(data);
        }

        String service = URLEncoder.encode(casProperties.getServiceUrl(), StandardCharsets.UTF_8);
        String casLoginUrl = casProperties.getServerUrl() + "/login?service=" + service;
        data.put("loggedIn", false);
        data.put("casLoginUrl", casLoginUrl);
        return Result.success(data);
    }

    @PostMapping("/logout")
    public Result<Map<String, Object>> logout() {
        Map<String, Object> data = new HashMap<>();
        if (StpUtil.isLogin()) {
            StpUtil.logout();
        }
        String service = URLEncoder.encode(casProperties.getServiceUrl(), StandardCharsets.UTF_8);
        String casLogoutUrl = casProperties.getServerUrl() + "/logout?service=" + service;
        data.put("casLogoutUrl", casLogoutUrl);
        return Result.success(data);
    }
}

