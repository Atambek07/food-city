package kg.foodcity.core.auth;

import java.util.List;
import java.util.Map;
import kg.foodcity.core.audit.AuditService;
import kg.foodcity.core.auth.dto.UserRequest;
import kg.foodcity.core.auth.dto.UserResponse;
import kg.foodcity.core.common.error.BadRequestException;
import kg.foodcity.core.common.error.ConflictException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.hall.HallRepository;
import kg.foodcity.core.venue.VenueRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Админка пользователей (ТЗ §4, §6.13; решения — СРС/docs/decisions.md, AT-02b).
 * Точка нужна повару и менеджеру, зал — официанту; у остальных ролей эти поля обнуляются.
 * Админ не может отключить, понизить или удалить сам себя: иначе система может остаться без админа.
 */
@Service
@Transactional(readOnly = true)
public class AdminUserService {

    private final AppUserRepository userRepository;
    private final VenueRepository venueRepository;
    private final HallRepository hallRepository;
    private final PasswordEncoder passwordEncoder;

    private final AuditService audit;

    public AdminUserService(AppUserRepository userRepository, VenueRepository venueRepository,
            HallRepository hallRepository, PasswordEncoder passwordEncoder, AuditService audit) {
        this.audit = audit;
        this.userRepository = userRepository;
        this.venueRepository = venueRepository;
        this.hallRepository = hallRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public List<UserResponse> list(Role role) {
        List<AppUser> users = role == null
                ? userRepository.findAllByOrderByIdAsc()
                : userRepository.findAllByRoleOrderByIdAsc(role);
        return users.stream().map(UserResponse::from).toList();
    }

    public UserResponse get(Long id) {
        return UserResponse.from(getUser(id));
    }

    @Transactional
    public UserResponse create(UserRequest request) {
        if (request.password() == null) {
            throw new BadRequestException("Укажите пароль");
        }
        String email = normalizeEmail(request.email());
        if (userRepository.existsByPhone(request.phone())) {
            throw phoneTaken(request.phone());
        }
        if (email != null && userRepository.existsByEmail(email)) {
            throw emailTaken();
        }
        AppUser user = new AppUser();
        apply(request, email, user);
        AppUser saved = userRepository.save(user);
        // без пароля и телефона: журнал читают люди, ПДн там не нужны
        audit.record("USER_CREATE", "user", saved.getId(), Map.of("role", saved.getRole().name()));
        return UserResponse.from(saved);
    }

    @Transactional
    public UserResponse update(Long id, UserRequest request, Long currentUserId) {
        AppUser user = getUser(id);
        String email = normalizeEmail(request.email());
        if (userRepository.existsByPhoneAndIdNot(request.phone(), id)) {
            throw phoneTaken(request.phone());
        }
        if (email != null && userRepository.existsByEmailAndIdNot(email, id)) {
            throw emailTaken();
        }
        if (id.equals(currentUserId)
                && (request.role() != Role.ADMIN || Boolean.FALSE.equals(request.active()))) {
            throw new ConflictException("Нельзя отключить себя или снять с себя роль ADMIN");
        }
        Role oldRole = user.getRole();
        boolean wasActive = user.isActive();
        apply(request, email, user);
        audit.record("USER_UPDATE", "user", id, Map.of("oldRole", oldRole.name(), "role", user.getRole().name(),
                "wasActive", wasActive, "active", user.isActive(), "passwordChanged", request.password() != null));
        return UserResponse.from(user);
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        if (id.equals(currentUserId)) {
            throw new ConflictException("Нельзя удалить самого себя");
        }
        AppUser user = getUser(id);
        try {
            userRepository.delete(user);
            userRepository.flush();
            audit.record("USER_DELETE", "user", id, Map.of("role", user.getRole().name()));
        } catch (DataIntegrityViolationException e) {
            // На пользователя ссылаются другие таблицы (брони и т. п.): удалять нельзя, только отключить
            throw new ConflictException("У пользователя есть связанные данные, отключите его (active=false)");
        }
    }

    private void apply(UserRequest request, String email, AppUser user) {
        Role role = request.role();
        Long venueId = needsVenue(role) ? request.venueId() : null;
        Long hallId = needsHall(role) ? request.hallId() : null;
        if (needsVenue(role) && venueId == null) {
            throw new BadRequestException("Для роли " + role + " укажите точку (venueId)");
        }
        if (venueId != null && !venueRepository.existsById(venueId)) {
            throw new BadRequestException("Точка с id " + venueId + " не найдена");
        }
        if (needsHall(role) && hallId == null) {
            throw new BadRequestException("Для роли " + role + " укажите зал (hallId)");
        }
        if (hallId != null && !hallRepository.existsById(hallId)) {
            throw new BadRequestException("Зал с id " + hallId + " не найден");
        }
        user.setPhone(request.phone());
        user.setName(request.name());
        user.setEmail(email);
        user.setRole(role);
        user.setVenueId(venueId);
        user.setHallId(hallId);
        if (request.password() != null) {
            user.setPasswordHash(passwordEncoder.encode(request.password()));
        }
        if (request.active() != null) {
            user.setActive(request.active());
        }
        if (request.lang() != null) {
            user.setLang(request.lang());
        }
    }

    private static boolean needsVenue(Role role) {
        return role == Role.COOK || role == Role.VENUE_MANAGER;
    }


    private static boolean needsHall(Role role) {

        return role == Role.WAITER || role == Role.FLOOR_ADMIN;

    }

    // пустая строка = email не указан, как при регистрации
    private static String normalizeEmail(String email) {
        return email == null || email.isBlank() ? null : email.trim();
    }

    private AppUser getUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Пользователь с id " + id + " не найден"));
    }

    private static ConflictException phoneTaken(String phone) {
        return new ConflictException("Телефон " + phone + " уже зарегистрирован");
    }

    private static ConflictException emailTaken() {
        return new ConflictException("Email уже зарегистрирован");
    }
}
