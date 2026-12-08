package com.bridgelabz.payledger.repository;

import com.bridgelabz.payledger.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * PostgreSQL persistence operations for {@code payledger.app_user}.
 */
public interface AppUserRepository extends JpaRepository<AppUser, Long> {

    boolean existsByUsernameIgnoreCase(String username);

    boolean existsByEmailIgnoreCase(String email);

    boolean existsByMobile(String mobile);

    Optional<AppUser> findByKeycloakUserId(String keycloakUserId);

    Optional<AppUser> findByUsernameIgnoreCase(String username);

    Optional<AppUser> findByUsernameIgnoreCaseAndRealmName(String username, String realmName);

    List<AppUser> findByRealmNameAndStatusOrderByNameAsc(String realmName, String status);
}
