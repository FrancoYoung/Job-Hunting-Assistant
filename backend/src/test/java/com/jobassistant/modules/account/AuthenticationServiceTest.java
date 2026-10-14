package com.jobassistant.modules.account;

import com.jobassistant.modules.account.domain.AccountPrincipal;
import com.jobassistant.modules.account.domain.AccountUser;
import com.jobassistant.modules.account.repository.AccountRepository;
import com.jobassistant.modules.account.service.AccountException;
import com.jobassistant.modules.account.service.AuthenticationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthenticationServiceTest {
    private AccountRepository accounts;
    private PasswordEncoder passwords;
    private AuthenticationService service;

    @BeforeEach
    void setUp() {
        accounts = mock(AccountRepository.class);
        passwords = new DelegatingPasswordEncoder("argon2", Map.of(
            "argon2", new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2)
        ));
        service = new AuthenticationService(accounts, passwords);
    }

    @Test
    void registrationNormalizesUsernameAndCreatesStudentWithRealHash() {
        String password = "  correct password  ";
        AccountPrincipal principal = service.register("  Student_One  ", password);
        ArgumentCaptor<AccountUser> saved = ArgumentCaptor.forClass(AccountUser.class);
        verify(accounts).insert(saved.capture());
        AccountUser account = saved.getValue();
        assertThat(account.usernameNormalized()).isEqualTo("student_one");
        assertThat(account.username()).isEqualTo("student_one");
        assertThat(account.role()).isEqualTo("STUDENT");
        assertThat(account.status()).isEqualTo("ACTIVE");
        assertThat(account.passwordHash()).startsWith("{argon2}$argon2id$").isNotEqualTo(password);
        assertThat(passwords.matches(password, account.passwordHash())).isTrue();
        assertThat(passwords.matches(password.strip(), account.passwordHash())).isFalse();
        assertThat(account.toString()).doesNotContain(password, account.passwordHash());
        assertThat(principal.currentUser().role()).isEqualTo("STUDENT");
        assertThat(principal.authorities()).extracting("authority").containsExactly("ROLE_STUDENT");
    }

    @Test
    void databaseUniqueViolationStillReturnsUsernameTakenAfterPassingPrecheck() {
        doThrow(new DuplicateKeyException("constraint details must not be returned"))
            .when(accounts).insert(any(AccountUser.class));
        assertThatThrownBy(() -> service.register("student_one", "correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> {
                AccountException accountError = (AccountException) error;
                assertThat(accountError.status()).isEqualTo(HttpStatus.CONFLICT);
                assertThat(accountError.code()).isEqualTo("USERNAME_TAKEN");
                assertThat(accountError.getMessage()).doesNotContain("constraint");
            });
    }

    @Test
    void existingNormalizedNameCannotBeRegisteredAgain() {
        when(accounts.findByUsernameNormalized("student_one"))
            .thenReturn(Optional.of(account("ACTIVE", passwords.encode("correct password"))));
        assertThatThrownBy(() -> service.register("STUDENT_ONE", "different password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("USERNAME_TAKEN"));
        verify(accounts, never()).insert(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {12, 128})
    void passwordLengthCountsUnicodeCodePointsRatherThanUtf16Units(int length) {
        String password = "😀".repeat(length);
        service.register("student_one", password);
        ArgumentCaptor<AccountUser> saved = ArgumentCaptor.forClass(AccountUser.class);
        verify(accounts).insert(saved.capture());
        assertThat(passwords.matches(password, saved.getValue().passwordHash())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {11, 129})
    void passwordOutsideUnicodeBoundsIsRejectedWithoutTouchingStorage(int length) {
        assertThatThrownBy(() -> service.register("student_one", "😀".repeat(length)))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).fieldErrors()).containsKey("password"));
        verifyNoInteractions(accounts);
    }

    @Test
    void malformedUnicodeAndNonAsciiUsernamesAreRejected() {
        assertThatThrownBy(() -> service.register("student_one", "correctpassword\uD800"))
            .isInstanceOf(AccountException.class);
        assertThatThrownBy(() -> service.register("学生_one", "correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).fieldErrors()).containsKey("username"));
        verifyNoInteractions(accounts);
    }

    @Test
    void unknownUsernameAndWrongPasswordReturnSameError() {
        when(accounts.findByUsernameNormalized("known_user"))
            .thenReturn(Optional.of(account("ACTIVE", passwords.encode("correct password"))));
        AccountException unknown = catchThrowableOfType(
            () -> service.authenticate("missing_user", "incorrect password"), AccountException.class
        );
        AccountException wrong = catchThrowableOfType(
            () -> service.authenticate("known_user", "incorrect password"), AccountException.class
        );
        assertThat(unknown.status()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknown.code()).isEqualTo("INVALID_CREDENTIALS");
        assertThat(wrong.code()).isEqualTo(unknown.code());
        assertThat(wrong.getMessage()).isEqualTo(unknown.getMessage());
    }

    @Test
    void unknownUsernameStillRunsAdaptivePasswordCheck() {
        PasswordEncoder encoder = mock(PasswordEncoder.class);
        when(encoder.encode(anyString())).thenReturn("dummy_hash");
        AuthenticationService otherService = new AuthenticationService(accounts, encoder);
        assertThatThrownBy(() -> otherService.authenticate("missing_user", "incorrect password"))
            .isInstanceOf(AccountException.class);
        verify(encoder).matches("incorrect password", "dummy_hash");
    }

    @Test
    void restrictionsAreOnlyRevealedAfterCorrectPassword() {
        when(accounts.findByUsernameNormalized("student_one"))
            .thenReturn(Optional.of(account("DISABLED", passwords.encode("correct password"))));
        assertThatThrownBy(() -> service.authenticate("student_one", "incorrect password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("INVALID_CREDENTIALS"));
        assertThatThrownBy(() -> service.authenticate("student_one", "correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> {
                assertThat(((AccountException) error).code()).isEqualTo("ACCOUNT_DISABLED");
                assertThat(((AccountException) error).status()).isEqualTo(HttpStatus.FORBIDDEN);
            });
    }

    @Test
    void deletingAndDeletedAccountsCannotEstablishIdentity() {
        String hash = passwords.encode("correct password");
        when(accounts.findByUsernameNormalized("deleting_user")).thenReturn(Optional.of(account("DELETING", hash)));
        when(accounts.findByUsernameNormalized("deleted_user")).thenReturn(Optional.of(account("DELETED", hash)));
        assertThatThrownBy(() -> service.authenticate("deleting_user", "correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("ACCOUNT_DELETING"));
        assertThatThrownBy(() -> service.authenticate("deleted_user", "correct password"))
            .isInstanceOf(AccountException.class)
            .satisfies(error -> assertThat(((AccountException) error).code()).isEqualTo("INVALID_CREDENTIALS"));
    }

    @Test
    void serializedSessionPrincipalNeverContainsPasswordOrHash() throws Exception {
        String password = "  correct password  ";
        String hash = passwords.encode(password);
        when(accounts.findByUsernameNormalized("student_one"))
            .thenReturn(Optional.of(account("ACTIVE", hash)));
        AccountPrincipal principal = service.authenticate(" STUDENT_ONE ", password);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(principal);
        }
        assertThat(bytes.toString(StandardCharsets.ISO_8859_1)).doesNotContain(password, hash, "passwordHash");
        assertThat(principal.userId()).isEqualTo("user_demo_1");
    }

    private static AccountUser account(String status, String hash) {
        Instant now = Instant.now();
        return new AccountUser("user_demo_1", "student_one", "student_one", hash,
            "STUDENT", status, 1, 1, now, now);
    }
}
