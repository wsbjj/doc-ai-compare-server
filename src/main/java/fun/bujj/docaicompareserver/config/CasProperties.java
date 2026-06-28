package fun.bujj.docaicompareserver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "cas")
public class CasProperties {

    private static final String DEFAULT_SKIP_LOGIN_ID = "cas-skip-user";

    /**
     * CAS 服务器基础地址，例如：https://hscas.hstc.edu.cn/cas
     */
    private String serverUrl;

    /**
     * 本系统在 CAS 中配置的 service 回调地址，例如：http://192.168.4.196:8088/sso/login
     */
    private String serviceUrl;

    /**
     * 登录路径，例如：/login
     */
    private String loginPath = "/login";

    /**
     * 退出路径，例如：/logout
     */
    private String logoutPath = "/logout";

    /**
     * 票据校验路径，例如：/serviceValidate
     */
    private String serviceValidatePath = "/serviceValidate";

    /**
     * 在线状态检测路径，例如：/login/userOnlineDetect
     */
    private String userOnlineDetectPath = "/login/userOnlineDetect";

    /**
     * 本地开发/内网调试开关：开启后跳过 CAS，直接使用下面的本地登录身份。
     * 生产环境保持 false。
     */
    private boolean skipEnabled = false;

    /**
     * CAS 跳过模式下写入 Sa-Token 的 loginId。
     */
    private String skipLoginId = DEFAULT_SKIP_LOGIN_ID;

    /**
     * CAS 跳过模式下返回给前端展示的姓名。
     */
    private String skipRealName = "LocalDev";

    private String skipAvatar = "";

    private String skipIdentityTypeId = "";

    private String skipIdentityTypeCode = "T01";

    private String skipIdentityTypeName = "CAS_SKIP";

    public String getServerUrl() {
        return serverUrl;
    }

    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }

    public String getServiceUrl() {
        return serviceUrl;
    }

    public void setServiceUrl(String serviceUrl) {
        this.serviceUrl = serviceUrl;
    }

    public String getLoginPath() {
        return loginPath;
    }

    public void setLoginPath(String loginPath) {
        this.loginPath = loginPath;
    }

    public String getLogoutPath() {
        return logoutPath;
    }

    public void setLogoutPath(String logoutPath) {
        this.logoutPath = logoutPath;
    }

    public String getServiceValidatePath() {
        return serviceValidatePath;
    }

    public void setServiceValidatePath(String serviceValidatePath) {
        this.serviceValidatePath = serviceValidatePath;
    }

    public String getUserOnlineDetectPath() {
        return userOnlineDetectPath;
    }

    public void setUserOnlineDetectPath(String userOnlineDetectPath) {
        this.userOnlineDetectPath = userOnlineDetectPath;
    }

    public boolean isSkipEnabled() {
        return skipEnabled;
    }

    public void setSkipEnabled(boolean skipEnabled) {
        this.skipEnabled = skipEnabled;
    }

    public String getSkipLoginId() {
        return skipLoginId;
    }

    public void setSkipLoginId(String skipLoginId) {
        this.skipLoginId = skipLoginId;
    }

    public String getSkipRealName() {
        return skipRealName;
    }

    public void setSkipRealName(String skipRealName) {
        this.skipRealName = skipRealName;
    }

    public String getSkipAvatar() {
        return skipAvatar;
    }

    public void setSkipAvatar(String skipAvatar) {
        this.skipAvatar = skipAvatar;
    }

    public String getSkipIdentityTypeId() {
        return skipIdentityTypeId;
    }

    public void setSkipIdentityTypeId(String skipIdentityTypeId) {
        this.skipIdentityTypeId = skipIdentityTypeId;
    }

    public String getSkipIdentityTypeCode() {
        return skipIdentityTypeCode;
    }

    public void setSkipIdentityTypeCode(String skipIdentityTypeCode) {
        this.skipIdentityTypeCode = skipIdentityTypeCode;
    }

    public String getSkipIdentityTypeName() {
        return skipIdentityTypeName;
    }

    public void setSkipIdentityTypeName(String skipIdentityTypeName) {
        this.skipIdentityTypeName = skipIdentityTypeName;
    }

    public String getEffectiveSkipLoginId() {
        return hasText(skipLoginId) ? skipLoginId.trim() : DEFAULT_SKIP_LOGIN_ID;
    }

    public String getEffectiveSkipRealName() {
        return hasText(skipRealName) ? skipRealName.trim() : getEffectiveSkipLoginId();
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}

