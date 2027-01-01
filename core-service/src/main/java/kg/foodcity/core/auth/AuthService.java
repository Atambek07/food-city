package kg.foodcity.core.auth;

import kg.foodcity.core.auth.dto.LoginRequest;
import kg.foodcity.core.auth.dto.RegisterRequest;
import kg.foodcity.core.auth.dto.TokenResponse;
import kg.foodcity.core.auth.dto.UserResponse;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.error.UnauthorizedException;
import kg.foodcity.core.common.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Регистрация, вход, обновление токенов (ТЗ §4, §14; ADR 0002).
 * Ошибка входа одна и та же для «нет такого телефона» и «неверный пароль»: не подсказываем, какие номера есть в базе.
 */
@Service
@Transactional(readOnly = true)
public class AuthService {

    private static final String BAD_CREDENTIALS = "Неверный телефон или пароль";

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttempts loginAttempts;
    // Хэш-пустышка: для несуществующего телефона BCrypt тоже считается, и по времени ответа номера не перебрать
    private final String dummyHash;

    public AuthService(AppUserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
            LoginAttempts loginAttempts) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginAttempts = loginAttempts;
        this.dummyHash = passwordEncoder.encode("dummy-password");
    }

    /** Самостоятельно регистрируется только клиент; сотрудников заводит админ. */
    @Transactional
    public TokenResponse register(RegisterRequest request) {
        if (userRepository.existsByPhone(request.phone())) {
            throw new ConflictException("Телефон " + request.phone() + " уже зарегистрирован");
        }
        // пустая строка = email не указан: иначе второй пользователь без email получил бы ложный 409
        String email = request.email() == null || request.email().isBlank() ? null : request.email().trim();
        if (email != null && userRepository.existsByEmail(email)) {
            throw new ConflictException("Email уже зарегистрирован");
        }
        AppUser user = new AppUser();
        user.setPhone(request.phone());
        user.setName(request.name());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(Role.CUSTOMER);
        if (request.lang() != null) {
            user.setLang(request.lang());
        }
        return tokens(userRepository.save(user));
    }

    public TokenResponse login(LoginRequest request) {
        loginAttempts.checkAllowed(request.phone());
        AppUser user = userRepository.findByPhone(request.phone()).orElse(null);
        String hash = user == null ? dummyHash : user.getPasswordHash();
        if (!passwordEncoder.matches(request.password(), hash) || user == null) {
            loginAttempts.failed(request.phone());
            throw new UnauthorizedException(BAD_CREDENTIALS);
        }
        loginAttempts.succeeded(request.phone());
        return tokens(activeOrThrow(user));
    }

    /**
     * Новая пара токенов по refresh. Пользователя читаем из БД заново: отключённый сотрудник не получит новый
     * access, а смена роли или точки попадёт в новый токен.
     */
    public TokenResponse refresh(String refreshToken) {
        JwtService.RefreshClaims claims = jwtService.parseRefresh(refreshToken);
        AppUser user = userRepository.findById(claims.userId())
                .orElseThrow(() -> new UnauthorizedException("Пользователь не найден, войдите заново"));
        if (claims.tokenVersion() != user.getTokenVersion()) {
            throw new UnauthorizedException("Пароль изменён, войдите заново");
        }
        return tokens(activeOrThrow(user));
    }

    public UserResponse me(Long userId) {
        return userRepository.findById(userId)
                .map(UserResponse::from)
                .orElseThrow(() -> new NotFoundException("Пользователь не найден"));
    }

    private static AppUser activeOrThrow(AppUser user) {
        if (!user.isActive()) {
            throw new UnauthorizedException("Аккаунт отключён, обратитесь к администратору");
        }
        return user;
    }

    private TokenResponse tokens(AppUser user) {
        return new TokenResponse(jwtService.access(user), jwtService.refresh(user),
                jwtService.accessTtl().toSeconds(), UserResponse.from(user));
    }
}
