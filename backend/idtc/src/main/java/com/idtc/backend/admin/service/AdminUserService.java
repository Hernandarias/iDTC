package com.idtc.backend.admin.service;

import com.idtc.backend.admin.dto.AdminUserRequest;
import com.idtc.backend.admin.dto.AdminUserResponse;
import com.idtc.backend.admin.dto.AdminUserSearchField;
import com.idtc.backend.admin.dto.AdminUserSortField;
import com.idtc.backend.admin.dto.CreatedUserResponse;
import com.idtc.backend.admin.dto.TemporaryPasswordResponse;
import com.idtc.backend.auth.entity.Role;
import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.auth.repository.RefreshTokenRepository;
import com.idtc.backend.auth.repository.RoleRepository;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.api.PageResponse;
import com.idtc.backend.shared.util.SecurityContextUtil;
import java.security.SecureRandom;
import java.util.Locale;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminUserService {

    private static final String ADMIN_ROLE = "ADMIN";
    private static final String PASSWORD_ALPHABET =
        "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%";
    private static final String PASSWORD_LETTERS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final String PASSWORD_DIGITS = "23456789";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecureRandom secureRandom = new SecureRandom();

    public AdminUserService(
        UserRepository userRepository,
        RoleRepository roleRepository,
        RefreshTokenRepository refreshTokenRepository,
        PasswordEncoder passwordEncoder
    ) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserResponse> list(
        String search,
        AdminUserSearchField searchField,
        String role,
        UserStatus status,
        int page,
        int size
    ) {
        return list(search, searchField, role, status, page, size, AdminUserSortField.USER, "ASC");
    }

    @Transactional(readOnly = true)
    public PageResponse<AdminUserResponse> list(
        String search,
        AdminUserSearchField searchField,
        String role,
        UserStatus status,
        int page,
        int size,
        AdminUserSortField sortBy,
        String sortDir
    ) {
        String normalizedSearch = normalizeFilter(search);
        if (normalizedSearch == null) {
            normalizedSearch = "";
        }
        if (searchField == AdminUserSearchField.FULL_NAME) {
            normalizedSearch = normalizedSearch.replaceAll("(?U)\\s+", " ");
        }
        String normalizedRole = normalizeFilter(role);
        if (normalizedRole != null) {
            normalizedRole = normalizedRole.toUpperCase(Locale.ROOT);
        }

        PageRequest pageable = PageRequest.of(
            Math.max(page, 0),
            Math.min(Math.max(size, 1), 100),
            resolveSort(sortBy, sortDir)
        );

        Page<AdminUserResponse> users = userRepository
            .findAdminUsers(normalizedSearch, searchField.name(), normalizedRole, status, pageable)
            .map(this::toResponse);
        return PageResponse.from(users);
    }

    private Sort resolveSort(AdminUserSortField sortBy, String sortDir) {
        AdminUserSortField field = AdminUserSortField.USER;
        if (sortBy != null) {
            field = sortBy;
        }
        Sort.Direction direction = Sort.Direction.ASC;
        if (sortDir != null && "DESC".equalsIgnoreCase(sortDir.trim())) {
            direction = Sort.Direction.DESC;
        }
        return switch (field) {
            case USER -> Sort.by(
                new Sort.Order(direction, "firstName").ignoreCase(),
                new Sort.Order(direction, "lastName").ignoreCase(),
                new Sort.Order(direction, "email").ignoreCase()
            );
            case DOCUMENT -> Sort.by(
                new Sort.Order(direction, "document").ignoreCase(),
                Sort.Order.asc("id")
            );
            case ROLE -> Sort.by(
                new Sort.Order(direction, "role.name").ignoreCase(),
                Sort.Order.asc("firstName").ignoreCase(),
                Sort.Order.asc("lastName").ignoreCase()
            );
            case INSTITUTION -> Sort.by(
                new Sort.Order(direction, "institution").ignoreCase(),
                Sort.Order.asc("firstName").ignoreCase(),
                Sort.Order.asc("lastName").ignoreCase()
            );
            case STATUS -> Sort.by(
                new Sort.Order(direction, "status"),
                Sort.Order.asc("firstName").ignoreCase(),
                Sort.Order.asc("lastName").ignoreCase()
            );
            case LAST_LOGIN -> Sort.by(
                new Sort.Order(direction, "lastLoginAt").nullsLast(),
                Sort.Order.asc("id")
            );
        };
    }

    @Transactional
    public CreatedUserResponse create(AdminUserRequest request) {
        validateUnique(request.email(), null);
        Role role = findRole(request.role());
        boolean generatedPassword = request.password() == null;
        String password;
        if (generatedPassword) {
            password = generateTemporaryPassword();
        } else {
            password = request.password();
        }

        User user = new User();
        apply(user, request, role);
        user.setPassword(passwordEncoder.encode(password));
        user.setMustChangePassword(generatedPassword);

        String temporaryPassword = null;
        if (generatedPassword) {
            temporaryPassword = password;
        }
        return new CreatedUserResponse(toResponse(userRepository.save(user)), temporaryPassword);
    }

    @Transactional
    public AdminUserResponse update(Long id, AdminUserRequest request) {
        if (request.password() != null) {
            throw new ApiException(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_ERROR",
                "La contraseña inicial solo puede indicarse al crear un usuario"
            );
        }
        User user = findUser(id);
        validateUnique(request.email(), id);
        ensureAdminContinuity(user, request.role(), request.status());
        ensureNotSelfDisabled(user, request.status());

        Role role = findRole(request.role());
        apply(user, request, role);
        if (request.status() == UserStatus.INACTIVE) {
            refreshTokenRepository.deleteByUser_Id(user.getId());
        }
        return toResponse(userRepository.save(user));
    }

    @Transactional
    public AdminUserResponse changeStatus(Long id, UserStatus status) {
        User user = findUser(id);
        String currentRole = user.getRole().getName();
        ensureAdminContinuity(user, currentRole, status);
        ensureNotSelfDisabled(user, status);

        user.setStatus(status);
        if (status == UserStatus.INACTIVE) {
            refreshTokenRepository.deleteByUser_Id(user.getId());
        }
        return toResponse(userRepository.save(user));
    }

    @Transactional
    public TemporaryPasswordResponse resetPassword(Long id) {
        User user = findUser(id);
        String temporaryPassword = generateTemporaryPassword();
        user.setPassword(passwordEncoder.encode(temporaryPassword));
        user.setMustChangePassword(true);
        refreshTokenRepository.deleteByUser_Id(user.getId());
        userRepository.save(user);
        return new TemporaryPasswordResponse(temporaryPassword);
    }

    private void apply(User user, AdminUserRequest request, Role role) {
        user.setEmail(request.email().trim().toLowerCase(Locale.ROOT));
        user.setDocument(request.document().trim());
        user.setFirstName(request.firstName().trim());
        user.setLastName(request.lastName().trim());
        user.setInstitution(request.institution().trim());
        user.setStatus(request.status());
        user.setPreferredLocale(request.preferredLocale());
        user.setRole(role);
    }

    private void validateUnique(String email, Long excludedId) {
        boolean emailExists;
        if (excludedId == null) {
            emailExists = userRepository.existsByEmailIgnoreCase(email.trim());
        } else {
            emailExists = userRepository.existsByEmailIgnoreCaseAndIdNot(email.trim(), excludedId);
        }
        if (emailExists) {
            throw new ApiException(HttpStatus.CONFLICT, "USER_EMAIL_EXISTS", "Email already exists");
        }
    }

    private void ensureAdminContinuity(User user, String nextRole, UserStatus nextStatus) {
        boolean isActiveAdmin =
            user.getStatus() == UserStatus.ACTIVE && ADMIN_ROLE.equals(user.getRole().getName());
        boolean remainsActiveAdmin = nextStatus == UserStatus.ACTIVE && ADMIN_ROLE.equals(nextRole);
        if (
            isActiveAdmin &&
            !remainsActiveAdmin &&
            userRepository.countByStatusAndRole_Name(UserStatus.ACTIVE, ADMIN_ROLE) <= 1
        ) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "USER_LAST_ADMIN",
                "The last active administrator cannot be changed"
            );
        }
    }

    private void ensureNotSelfDisabled(User user, UserStatus nextStatus) {
        String currentEmail = SecurityContextUtil.getCurrentUserEmail();
        if (nextStatus == UserStatus.INACTIVE && user.getEmail().equalsIgnoreCase(currentEmail)) {
            throw new ApiException(
                HttpStatus.CONFLICT,
                "USER_SELF_DISABLE",
                "You cannot disable your own user"
            );
        }
    }

    private User findUser(Long id) {
        return userRepository
            .findById(id)
            .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
    }

    private Role findRole(String name) {
        return roleRepository
            .findByName(name)
            .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Unknown role"));
    }

    private String generateTemporaryPassword() {
        char[] password = new char[14];
        password[0] = PASSWORD_LETTERS.charAt(secureRandom.nextInt(PASSWORD_LETTERS.length()));
        password[1] = PASSWORD_DIGITS.charAt(secureRandom.nextInt(PASSWORD_DIGITS.length()));
        for (int index = 2; index < password.length; index++) {
            password[index] = PASSWORD_ALPHABET.charAt(secureRandom.nextInt(PASSWORD_ALPHABET.length()));
        }
        for (int index = password.length - 1; index > 0; index--) {
            int other = secureRandom.nextInt(index + 1);
            char swap = password[index];
            password[index] = password[other];
            password[other] = swap;
        }
        return new String(password);
    }

    private String normalizeFilter(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private AdminUserResponse toResponse(User user) {
        return new AdminUserResponse(
            user.getId(),
            user.getEmail(),
            user.getDocument(),
            user.getFirstName(),
            user.getLastName(),
            user.getInstitution(),
            user.getStatus(),
            user.getPreferredLocale(),
            user.isMustChangePassword(),
            user.getRole().getName(),
            user.getCreatedAt(),
            user.getUpdatedAt(),
            user.getLastLoginAt()
        );
    }
}
