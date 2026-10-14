package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.security.AccountSessionService;
import com.jobassistant.modules.account.service.AccountService;
import com.jobassistant.modules.account.service.AuthenticationService;
import com.jobassistant.modules.account.web.AccountController;
import com.jobassistant.modules.account.web.CredentialsRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AccountControllerTest {
    @Test
    void alreadyCommittedAccountIsReportedAsCreatedEvenWhenSessionEstablishmentFails() {
        AuthenticationService authentication = mock(AuthenticationService.class);
        AccountSessionService sessions = mock(AccountSessionService.class);
        AccountPrincipal principal = new AccountPrincipal("user_demo_1", "student_one", "STUDENT", "ACTIVE", 1);
        when(authentication.register("student_one", "correct password")).thenReturn(principal);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        doThrow(new IllegalStateException("private infrastructure details"))
            .when(sessions).establish(principal, request, response);
        AccountController controller = new AccountController(authentication, mock(AuthenticationManager.class),
            mock(AccountService.class), sessions, mock(com.jobassistant.modules.account.service.GuestIdentityService.class));
        CredentialsRequest credentials = new CredentialsRequest();
        credentials.setUsername("student_one");
        credentials.setPassword("correct password");

        var result = controller.register(credentials, request, response);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getBody().code()).isEqualTo("OK");
        assertThat(result.getBody().data().authenticated()).isFalse();
        assertThat(result.getBody().data().user()).isEqualTo(principal.currentUser());
        assertThat(result.getBody().message()).contains("账号已创建", "登录").doesNotContain("private infrastructure details");
        verify(authentication, times(1)).register("student_one", "correct password");
        verify(sessions).logout(request, response);
        assertThat(credentials.toString()).doesNotContain("correct password");
    }
}
