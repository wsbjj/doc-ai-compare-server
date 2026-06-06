package fun.bujj.docaicompareserver.controller;

import fun.bujj.docaicompareserver.common.Result;
import fun.bujj.docaicompareserver.model.vo.AdminDocumentVO;
import fun.bujj.docaicompareserver.model.vo.AdminPageVO;
import fun.bujj.docaicompareserver.service.AdminAccessService;
import fun.bujj.docaicompareserver.service.AdminManagementService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminControllerAccessTest {

    @Test
    void nonAdminCannotListDocuments() {
        AdminAccessService adminAccessService = mock(AdminAccessService.class);
        AdminManagementService adminManagementService = mock(AdminManagementService.class);
        when(adminAccessService.isCurrentUserAdmin()).thenReturn(false);
        AdminController controller = new AdminController(adminAccessService, adminManagementService);

        ResponseEntity<Result<AdminPageVO<AdminDocumentVO>>> response =
                controller.listDocuments(1, 20, null, null, null);

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        assertEquals(403, response.getBody().getCode());
        assertNull(response.getBody().getData());
        verifyNoInteractions(adminManagementService);
    }
}
