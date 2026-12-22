package kg.foodcity.core.auth;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AdminBootstrapTest {

    private final AppUserRepository repository = mock(AppUserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private AdminBootstrap bootstrap(String phone, String password) {
        return new AdminBootstrap(repository, encoder, phone, password);
    }

    @Test
    void createsAdminWhenNoneExists() {
        bootstrap("+996700000001", "admin-pass").run(null);
        verify(repository).save(argThat(u -> u.getRole() == Role.ADMIN && u.getPhone().equals("+996700000001")
                && encoder.matches("admin-pass", u.getPasswordHash())));
    }

    @Test
    void skipsWhenPhoneBlankOrAdminExists() {
        bootstrap("", "").run(null);
        when(repository.existsByRole(Role.ADMIN)).thenReturn(true);
        bootstrap("+996700000001", "admin-pass").run(null);
        verify(repository, never()).save(any());
    }

    @Test
    void skipsWhenPhoneTakenByAnotherUser() {
        when(repository.existsByPhone("+996700000001")).thenReturn(true);
        bootstrap("+996700000001", "admin-pass").run(null);
        verify(repository, never()).save(any());
    }

    @Test
    void badPhoneOrShortPasswordStopsStartup() {
        assertThatThrownBy(() -> bootstrap("0700000001", "admin-pass").run(null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> bootstrap("+996700000001", "short").run(null)).isInstanceOf(IllegalStateException.class);
    }
}
