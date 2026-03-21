package fun.bujj.docaicompareserver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "cas")
public class CasProperties {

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
}

