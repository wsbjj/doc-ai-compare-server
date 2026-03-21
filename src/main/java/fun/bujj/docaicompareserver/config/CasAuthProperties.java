package fun.bujj.docaicompareserver.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * CAS 登录权限控制配置：
 * - 允许登录身份类型列表（identityTypeCode / identityTypeId）
 * - 特别允许登录白名单（cas:user / studentNo 等登录标识）
 */
@Component
@ConfigurationProperties(prefix = "cas.auth")
public class CasAuthProperties {

    /**
     * 允许的 identityTypeCode 列表（例如：admin）
     */
    private List<String> allowedIdentityTypeCodes = new ArrayList<>();

    /**
     * 允许的 identityTypeId 列表（例如：1 或其他 uuid/数值）
     */
    private List<String> allowedIdentityTypeIds = new ArrayList<>();

    /**
     * 白名单：允许登录的登录标识列表（优先匹配 cas:user / studentNo）
     * 逗号分隔：a,b,c
     */
    private List<String> whitelistLoginIds = new ArrayList<>();

    public List<String> getAllowedIdentityTypeCodes() {
        return allowedIdentityTypeCodes;
    }

    public void setAllowedIdentityTypeCodes(List<String> allowedIdentityTypeCodes) {
        this.allowedIdentityTypeCodes = allowedIdentityTypeCodes;
    }

    public List<String> getAllowedIdentityTypeIds() {
        return allowedIdentityTypeIds;
    }

    public void setAllowedIdentityTypeIds(List<String> allowedIdentityTypeIds) {
        this.allowedIdentityTypeIds = allowedIdentityTypeIds;
    }

    public List<String> getWhitelistLoginIds() {
        return whitelistLoginIds;
    }

    public void setWhitelistLoginIds(List<String> whitelistLoginIds) {
        this.whitelistLoginIds = whitelistLoginIds;
    }
}

