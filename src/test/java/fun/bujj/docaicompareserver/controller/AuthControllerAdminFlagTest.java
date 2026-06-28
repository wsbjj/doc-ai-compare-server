package fun.bujj.docaicompareserver.controller;

import cn.dev33.satoken.stp.StpUtil;
import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.config.CasProperties;
import fun.bujj.docaicompareserver.service.AdminAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class AuthControllerAdminFlagTest {

    @Test
    void meReturnsAdminFlagForLoggedInAdmin() {
        CasProperties casProperties = new CasProperties();
        casProperties.setServerUrl("https://cas.example.edu/cas");
        casProperties.setLoginPath("/login");
        casProperties.setServiceUrl("http://app.example/api/sso/login");
        AdminAccessService adminAccessService = mock(AdminAccessService.class);
        when(adminAccessService.isCurrentUserAdmin()).thenReturn(true);
        AuthController controller = new AuthController(casProperties, adminAccessService);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getCookies()).thenReturn(null);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(true);
            stp.when(StpUtil::getLoginId).thenReturn("202203049217");

            Result<Map<String, Object>> result = controller.me(request);

            assertEquals(200, result.getCode());
            assertTrue((Boolean) result.getData().get("isAdmin"));
        }
    }

    @Test
    void meReturnsLoggedInDevUserWhenCasSkipEnabled() {
        CasProperties casProperties = new CasProperties();
        casProperties.setServerUrl("https://cas.example.edu/cas");
        casProperties.setLoginPath("/login");
        casProperties.setServiceUrl("http://app.example/api/sso/login");
        casProperties.setSkipEnabled(true);
        casProperties.setSkipLoginId("dev-user");
        casProperties.setSkipRealName("Dev User");

        AdminAccessService adminAccessService = mock(AdminAccessService.class);
        when(adminAccessService.isCurrentUserAdmin()).thenReturn(false);
        AuthController controller = new AuthController(casProperties, adminAccessService);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getCookies()).thenReturn(null);

        try (MockedStatic<StpUtil> stp = mockStatic(StpUtil.class)) {
            stp.when(StpUtil::isLogin).thenReturn(false);

            Result<Map<String, Object>> result = controller.me(request);

            assertEquals(200, result.getCode());
            assertTrue((Boolean) result.getData().get("loggedIn"));
            assertEquals(false, result.getData().get("isAdmin"));
            @SuppressWarnings("unchecked")
            Map<String, Object> user = (Map<String, Object>) result.getData().get("user");
            assertEquals("dev-user", user.get("id"));
            assertEquals("dev-user", user.get("username"));
            assertEquals("Dev User", user.get("name"));
            assertEquals("dev-user", user.get("studentNo"));
            assertEquals(false, result.getData().containsKey("casLoginUrl"));
            stp.verify(() -> StpUtil.login("dev-user"));
        }
    }
}
