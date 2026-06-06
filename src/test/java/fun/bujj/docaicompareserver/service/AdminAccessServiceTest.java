package fun.bujj.docaicompareserver.service;

import fun.bujj.docaicompareserver.common.security.LoginIdProvider;
import fun.bujj.docaicompareserver.config.properties.AdminProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdminAccessServiceTest {

    @Test
    void allowsConfiguredLoginId() {
        AdminProperties properties = new AdminProperties();
        properties.setAllowedLoginIds(List.of("202203049217", "202303038136"));
        AdminAccessService service = new AdminAccessService(properties, loginId("202203049217"));

        assertTrue(service.isCurrentUserAdmin());
    }

    @Test
    void deniesWhenWhitelistIsEmpty() {
        AdminProperties properties = new AdminProperties();
        AdminAccessService service = new AdminAccessService(properties, loginId("202203049217"));

        assertFalse(service.isCurrentUserAdmin());
    }

    @Test
    void deniesWhenUserIsNotLoggedIn() {
        AdminProperties properties = new AdminProperties();
        properties.setAllowedLoginIds(List.of("202203049217"));
        AdminAccessService service = new AdminAccessService(properties, Optional::empty);

        assertFalse(service.isCurrentUserAdmin());
    }

    @Test
    void matchesTrimmedLoginIds() {
        AdminProperties properties = new AdminProperties();
        properties.setAllowedLoginIds(List.of(" 202203049217 "));
        AdminAccessService service = new AdminAccessService(properties, loginId("202203049217"));

        assertTrue(service.isCurrentUserAdmin());
    }

    private static LoginIdProvider loginId(String value) {
        return () -> Optional.of(value);
    }
}
