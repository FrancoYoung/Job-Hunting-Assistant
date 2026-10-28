package com.jobassistant.modules.aitools;

import com.jobassistant.modules.account.api.*;
import com.jobassistant.modules.account.api.orchestration.AccountWriteGuard;
import com.jobassistant.modules.aitools.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AiToolsAccountAccessTest {
    static final class Transactions extends AbstractPlatformTransactionManager {
        protected Object doGetTransaction() { return new Object(); }
        protected void doBegin(Object transaction, TransactionDefinition definition) { }
        protected void doCommit(DefaultTransactionStatus status) { }
        protected void doRollback(DefaultTransactionStatus status) { }
    }
    @Test void upstreamGuardRunsInsideShortTransactionBeforePublicationAndBlocksLateResult() {
        var accounts = mock(AccountApi.class); var guard = mock(AccountWriteGuard.class);
        var beans = new StaticListableBeanFactory(Map.of("tx", new Transactions()));
        var access = new AiToolsAccountAccess(accounts, guard, beans.getBeanProvider(PlatformTransactionManager.class));
        when(accounts.currentActor()).thenReturn(CurrentActor.forUser(new CurrentUser("u1", "student", "STUDENT")));
        assertThat(access.owner()).isEqualTo("USER:u1");
        var published = new AtomicBoolean();
        doAnswer(call -> { assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue(); return null; }).when(guard).requireActiveUserForWrite("u1");
        assertThat(access.publish("USER:u1", () -> { published.set(true); return "done"; })).isEqualTo("done");
        assertThat(published.get()).isTrue(); assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        published.set(false); doThrow(new IllegalStateException("account became disabled")).when(guard).requireActiveUserForWrite("u1");
        assertThatThrownBy(() -> access.publish("USER:u1", () -> { published.set(true); return "late"; }))
            .isInstanceOfSatisfying(CopilotException.class, e -> assertThat(e.code()).isEqualTo("ACCOUNT_NOT_WRITABLE"));
        assertThat(published.get()).isFalse(); verify(accounts, times(2)).requireOwner("USER", "u1");
    }
    @Test void anonymousAndLegacySessionOwnersCannotBecomeAccountResources() {
        var accounts = mock(AccountApi.class); when(accounts.currentActor()).thenReturn(CurrentActor.anonymous());
        var access = new AiToolsAccountAccess(accounts, mock(AccountWriteGuard.class), new StaticListableBeanFactory().getBeanProvider(PlatformTransactionManager.class));
        assertThatThrownBy(access::owner).isInstanceOf(CopilotException.class);
        assertThatThrownBy(() -> access.publish("old-session-id", () -> "no")).isInstanceOf(CopilotException.class);
    }
}
