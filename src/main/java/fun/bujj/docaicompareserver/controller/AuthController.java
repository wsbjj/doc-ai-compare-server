package fun.bujj.docaicompareserver.controller;

import cn.dev33.satoken.stp.StpUtil;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.config.CasProperties;
import fun.bujj.docaicompareserver.service.AdminAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URLEncoder;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 简单认证接口：
 * - /auth/me：前端用来判断是否已登录，如果未登录则返回 casLoginUrl
 * - /auth/logout：退出当前系统，并返回 casLogoutUrl 给前端跳转 CAS 退出
 */
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final CasProperties casProperties;
    private final AdminAccessService adminAccessService;

    /**
     * 前端地址，用于登录/退出后跳转，例如：http://192.168.4.196:5001/login
     */
    @Value("${app.frontend-url:/}")
    private String frontendUrl;

    @GetMapping("/me")
    public Result<Map<String, Object>> me(HttpServletRequest request) {
        Map<String, Object> data = new HashMap<>();

        if (casProperties.isSkipEnabled()) {
            return Result.success(buildSkipLoginData());
        }

        // 从 CAS 回调阶段写入的 cookie 里透传身份类型字段（用于前端测试 teacher/type_name/type_id）
        String realName = getCookieValue(request, "cas_realName");
        String studentNo = getCookieValue(request, "cas_studentNo");
        String avatar = getCookieValue(request, "cas_avatar");
        String identityTypeId = getCookieValue(request, "cas_identityTypeId");
        String identityTypeCode = getCookieValue(request, "cas_identityTypeCode");
        String identityTypeName = getCookieValue(request, "cas_identityTypeName");

        if (StpUtil.isLogin()) {
            data.put("loggedIn", true);
            data.put("isAdmin", adminAccessService.isCurrentUserAdmin());
            Map<String, Object> user = new HashMap<>();

            // Sa-Token 登录标识（你当前场景里 cas:user 就是学号）
            Object loginIdObj = StpUtil.getLoginId();
            String loginId = loginIdObj == null ? "" : loginIdObj.toString();
            user.put("username", loginId);
            user.put("id", loginId); // 兼容旧字段

            if (studentNo == null || studentNo.isBlank()) {
                studentNo = loginId;
            }
            user.put("name", realName);
            user.put("studentNo", studentNo);
            user.put("avatar", avatar);

            // 用空字符串兜底，避免 JSON 序列化把 null 字段省略导致前端拿到 undefined
            user.put("typeId", identityTypeId == null ? "" : identityTypeId);
            user.put("typeCode", identityTypeCode == null ? "" : identityTypeCode);
            user.put("typeName", identityTypeName == null ? "" : identityTypeName);
            data.put("user", user);
            return Result.success(data);
        }

        String service = URLEncoder.encode(casProperties.getServiceUrl(), StandardCharsets.UTF_8);
        String casLoginUrl = casProperties.getServerUrl()
                + casProperties.getLoginPath()
                + "?service=" + service;
        data.put("loggedIn", false);
        data.put("isAdmin", false);
        data.put("casLoginUrl", casLoginUrl);

        // 未登录也返回身份字段预览，方便前端测试“老师字段到底用 name 还是 id”
        Map<String, Object> userPreview = new HashMap<>();
        if (studentNo != null) userPreview.put("studentNo", studentNo);
        if (realName != null) userPreview.put("name", realName);
        if (avatar != null) userPreview.put("avatar", avatar);
        if (identityTypeId != null) userPreview.put("typeId", identityTypeId); else userPreview.put("typeId", "");
        if (identityTypeCode != null) userPreview.put("typeCode", identityTypeCode); else userPreview.put("typeCode", "");
        if (identityTypeName != null) userPreview.put("typeName", identityTypeName); else userPreview.put("typeName", "");
        if (!userPreview.isEmpty()) {
            data.put("userPreview", userPreview);
        }
        return Result.success(data);
    }

    /**
     * 提供一个显式的登录接口，方便前端 POST /auth/login 获取 CAS 登录地址。
     * 前端可直接拿到 casLoginUrl 后进行跳转。
     */
    @PostMapping("/login")
    public Result<Map<String, Object>> login() {
        if (casProperties.isSkipEnabled()) {
            return Result.success(buildSkipLoginData());
        }

        Map<String, Object> data = new HashMap<>();
        String service = URLEncoder.encode(casProperties.getServiceUrl(), StandardCharsets.UTF_8);
        String casLoginUrl = casProperties.getServerUrl()
                + casProperties.getLoginPath()
                + "?service=" + service;
        data.put("casLoginUrl", casLoginUrl);
        return Result.success(data);
    }

    @PostMapping("/logout")
    public Result<Map<String, Object>> logout() {
        Map<String, Object> data = new HashMap<>();
        if (StpUtil.isLogin()) {
            StpUtil.logout();
        }
        // 退出后希望回到前端登录页/首页，而不是本系统端口
        String service = URLEncoder.encode(frontendUrl, StandardCharsets.UTF_8);
        String casLogoutUrl = casProperties.getServerUrl()
                + casProperties.getLogoutPath()
                + "?service=" + service;
        data.put("casLogoutUrl", casLogoutUrl);
        return Result.success(data);
    }

    private String getCookieValue(HttpServletRequest request, String cookieName) {
        if (request == null || cookieName == null || cookieName.isBlank()) {
            return null;
        }
        if (request.getCookies() == null) {
            return null;
        }
        for (var cookie : request.getCookies()) {
            if (cookieName.equals(cookie.getName())) {
                String v = cookie.getValue();
                if (v == null) {
                    return null;
                }
                return URLDecoder.decode(v, StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    private Map<String, Object> buildSkipLoginData() {
        String loginId = casProperties.getEffectiveSkipLoginId();
        if (!StpUtil.isLogin()) {
            StpUtil.login(loginId);
        } else {
            Object currentLoginId = StpUtil.getLoginId();
            if (currentLoginId == null || !loginId.equals(currentLoginId.toString())) {
                StpUtil.logout();
                StpUtil.login(loginId);
            }
        }

        Map<String, Object> data = new HashMap<>();
        data.put("loggedIn", true);
        data.put("isAdmin", adminAccessService.isCurrentUserAdmin());

        Map<String, Object> user = new HashMap<>();
        user.put("username", loginId);
        user.put("id", loginId);
        user.put("name", casProperties.getEffectiveSkipRealName());
        user.put("studentNo", loginId);
        user.put("avatar", blankToEmpty(casProperties.getSkipAvatar()));
        user.put("typeId", blankToEmpty(casProperties.getSkipIdentityTypeId()));
        user.put("typeCode", blankToEmpty(casProperties.getSkipIdentityTypeCode()));
        user.put("typeName", blankToEmpty(casProperties.getSkipIdentityTypeName()));
        data.put("user", user);
        data.put("casSkipped", true);
        return data;
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value;
    }
}

