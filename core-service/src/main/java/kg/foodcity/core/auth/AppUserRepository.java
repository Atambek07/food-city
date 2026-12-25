package kg.foodcity.core.auth;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    Optional<AppUser> findByPhone(String phone);

    boolean existsByPhone(String phone);

    boolean existsByEmail(String email);

    boolean existsByRole(Role role);

    /** К залу привязан хоть один официант: такой зал удалять нельзя. */
    boolean existsByHallId(Long hallId);

    boolean existsByPhoneAndIdNot(String phone, Long id);

    boolean existsByEmailAndIdNot(String email, Long id);

    List<AppUser> findAllByOrderByIdAsc();

    List<AppUser> findAllByRoleOrderByIdAsc(Role role);

    List<AppUser> findAllByRoleAndVenueIdOrderByIdAsc(Role role, Long venueId);
}
