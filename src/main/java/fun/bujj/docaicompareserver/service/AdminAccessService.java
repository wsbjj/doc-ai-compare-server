package fun.bujj.docaicompareserver.service;

import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.config.properties.AdminProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class AdminAccessService {

    private final AdminProperties adminProperties;
    private final LoginIdProvider loginIdProvider;

    public boolean isCurrentUserAdmin() {
        return loginIdProvider.currentLoginId()
                .filter(this::isAdminLoginId)
                .isPresent();
    }

    public boolean isAdminLoginId(String loginId) {
        if (!StringUtils.hasText(loginId) || adminProperties.getAllowedLoginIds() == null) {
            return false;
        }
        String normalizedLoginId = loginId.trim();
        return adminProperties.getAllowedLoginIds().stream()
                .filter(StringUtils::hasText)
                .map(String::trim)
                .anyMatch(allowed -> allowed.equals(normalizedLoginId));
    }
}
