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
}

