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

    public AuthService(AppUserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    /** Самостоятельно регистрируется только клиент; сотрудников заводит админ. */
    @Transactional
    public TokenResponse register(RegisterRequest request) {
        if (userRepository.existsByPhone(request.phone())) {
            throw new ConflictException("Телефон " + request.phone() + " уже зарегистрирован");
        }
        if (request.email() != null && userRepository.existsByEmail(request.email())) {
            throw new ConflictException("Email уже зарегистрирован");
        }
        AppUser user = new AppUser();
        user.setPhone(request.phone());
        user.setName(request.name());
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(Role.CUSTOMER);
        if (request.lang() != null) {
            user.setLang(request.lang());
        }
        return tokens(userRepository.save(user));
    }

    public TokenResponse login(LoginRequest request) {
        AppUser user = userRepository.findByPhone(request.phone())
                .filter(u -> passwordEncoder.matches(request.password(), u.getPasswordHash()))
                .orElseThrow(() -> new UnauthorizedException(BAD_CREDENTIALS));
        return tokens(activeOrThrow(user));
    }

    /**
     * Новая пара токенов по refresh. Пользователя читаем из БД заново: отключённый сотрудник не получит новый
     * access, а смена роли или точки попадёт в новый токен.
     */
    public TokenResponse refresh(String refreshToken) {
        Long userId = jwtService.parseRefresh(refreshToken);
        AppUser user = userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Пользователь не найден, войдите заново"));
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
