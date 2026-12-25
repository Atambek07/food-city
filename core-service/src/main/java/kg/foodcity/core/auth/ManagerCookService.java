package kg.foodcity.core.auth;

import java.util.List;
import kg.foodcity.core.auth.dto.CookRequest;
import kg.foodcity.core.auth.dto.UserRequest;
import kg.foodcity.core.auth.dto.UserResponse;
import kg.foodcity.core.common.error.ForbiddenException;
import kg.foodcity.core.common.error.NotFoundException;
import kg.foodcity.core.common.security.OwnershipGuard;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Повара своей точки у менеджера (ТЗ §4 «повара точки», AT-13c). Проверки телефона, email и пароля —
 * в {@link AdminUserService}: здесь только роль COOK, точка из токена и запрет чужих сотрудников.
 */
@Service
@Transactional(readOnly = true)
public class ManagerCookService {

    private final AppUserRepository userRepository;
    private final AdminUserService adminUserService;
    private final OwnershipGuard ownershipGuard;

    public ManagerCookService(AppUserRepository userRepository, AdminUserService adminUserService,
            OwnershipGuard ownershipGuard) {
        this.userRepository = userRepository;
        this.adminUserService = adminUserService;
        this.ownershipGuard = ownershipGuard;
    }

    public List<UserResponse> list() {
        return userRepository.findAllByRoleAndVenueIdOrderByIdAsc(Role.COOK, ownershipGuard.currentVenueId())
                .stream().map(UserResponse::from).toList();
    }

    @Transactional
    public UserResponse create(CookRequest request) {
        return adminUserService.create(toUserRequest(request, ownershipGuard.currentVenueId()));
    }

    @Transactional
    public UserResponse update(Long id, CookRequest request, Long managerId) {
        Long venueId = ownershipGuard.currentVenueId();
        AppUser user = userRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Пользователь с id " + id + " не найден"));
        if (user.getRole() != Role.COOK || !venueId.equals(user.getVenueId())) {
            throw new ForbiddenException("Это не повар вашей точки");
        }
        return adminUserService.update(id, toUserRequest(request, venueId), managerId);
    }

    private static UserRequest toUserRequest(CookRequest r, Long venueId) {
        return new UserRequest(r.phone(), r.name(), r.email(), r.password(), Role.COOK, venueId, null, r.active(),
                r.lang());
    }
}
