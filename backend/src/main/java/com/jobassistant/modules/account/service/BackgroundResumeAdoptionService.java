package com.jobassistant.modules.account.service;

import com.jobassistant.modules.account.api.orchestration.BackgroundResumeAdoption;
import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.resume.api.ResumePublicationApi;
import com.jobassistant.shared.error.ModuleApiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import java.util.List;

@Service
@Profile("mysql")
public class BackgroundResumeAdoptionService implements BackgroundResumeAdoption {
    private final AccountRepository accounts;
    private final ObjectProvider<ResumePublicationApi> publications;

    public BackgroundResumeAdoptionService(AccountRepository accounts, ObjectProvider<ResumePublicationApi> publications) {
        this.accounts = accounts;
        this.publications = publications;
    }

    @Override public void confirm(String persistedUserId, String resumeId, String taskId) {
        if (RequestContextHolder.getRequestAttributes() != null || SecurityContextHolder.getContext().getAuthentication() != null)
            throw new IllegalStateException("Background adoption requires a dedicated worker context");
        var account = accounts.findById(persistedUserId).filter(user -> "ACTIVE".equals(user.status()))
            .orElseThrow(() -> new ModuleApiException(403, "ACCOUNT_NOT_WRITABLE", "账号当前无法保存简历。"));
        // This identity has no administrative authorities and cannot be used for an arbitrary callback.
        var principal = new AccountPrincipal(account.userId(), account.username(), "STUDENT", account.status(), account.authVersion());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        try {
            SecurityContextHolder.setContext(context);
            publications.getObject().confirmAutomatic(resumeId, taskId);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
