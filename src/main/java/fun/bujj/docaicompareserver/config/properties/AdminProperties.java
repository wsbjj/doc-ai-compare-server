package fun.bujj.docaicompareserver.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@ConfigurationProperties(prefix = "app.admin")
public class AdminProperties {

    /**
     * Login ids allowed to access administrator APIs and pages.
     */
    private List<String> allowedLoginIds = new ArrayList<>();

    public List<String> getAllowedLoginIds() {
        return allowedLoginIds;
    }

    public void setAllowedLoginIds(List<String> allowedLoginIds) {
        this.allowedLoginIds = allowedLoginIds;
    }
}
