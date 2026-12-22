package kg.foodcity.core.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Первый админ из {@code ADMIN_PHONE} / {@code ADMIN_PASSWORD}: без него некому заводить сотрудников
 * через /api/admin/users. Создаётся один раз — если в БД ещё нет ни одного ADMIN.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String phone;
    private final String password;

    public AdminBootstrap(AppUserRepository userRepository, PasswordEncoder passwordEncoder,
            @Value("${app.bootstrap-admin.phone:}") String phone,
            @Value("${app.bootstrap-admin.password:}") String password) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.phone = phone;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (phone.isBlank() || userRepository.existsByRole(Role.ADMIN)) {
            return;
        }
        if (!phone.matches("\\+996\\d{9}")) {
            throw new IllegalStateException("ADMIN_PHONE должен быть в формате +996XXXXXXXXX");
        }
        if (password.length() < 8 || password.length() > 72) {
            throw new IllegalStateException("ADMIN_PASSWORD должен быть от 8 до 72 символов");
        }
        if (userRepository.existsByPhone(phone)) {
            log.warn("Первый админ не создан: телефон {} уже занят другим пользователем", phone);
            return;
        }
        AppUser admin = new AppUser();
        admin.setPhone(phone);
        admin.setName("Администратор");
        admin.setPasswordHash(passwordEncoder.encode(password));
        admin.setRole(Role.ADMIN);
        userRepository.save(admin);
        log.info("Создан первый админ {}", phone);
    }
}
