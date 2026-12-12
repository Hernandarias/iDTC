package com.idtc.backend.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.idtc.backend.admin.dto.AdminUserRequest;
import com.idtc.backend.admin.dto.AdminUserSearchField;
import com.idtc.backend.admin.dto.AdminUserSortField;
import com.idtc.backend.admin.service.AdminUserService;
import com.idtc.backend.auth.dto.ChangePasswordRequest;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.support.IdtcIntegrationTest;
import jakarta.validation.Validator;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@IdtcIntegrationTest
class UserAdministrationIntegrationTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AdminUserService adminUserService;

    @Autowired
    private Validator validator;

    @Test
    void passwordPolicyValidatesLengthAndCharacters() {
        assertThat(validator.validate(teacherRequest("Clave2026"))).isEmpty();
        assertThat(validator.validate(teacherRequest("123456"))).isNotEmpty();
        assertThat(validator.validate(new ChangePasswordRequest("anterior", "Clave2026"))).isEmpty();
        assertThat(validator.validate(new ChangePasswordRequest("anterior", "abc"))).isNotEmpty();
    }

    @Test
    void adminCreatesListsAndSortsUsers() {
        var created = adminUserService.create(teacherRequest(null));
        try {
            assertThat(created.temporaryPassword()).isNotBlank();
            assertThat(created.user().mustChangePassword()).isTrue();

            var found = adminUserService.list(
                "Ana Pérez",
                AdminUserSearchField.FULL_NAME,
                null,
                null,
                0,
                10,
                AdminUserSortField.USER,
                "ASC"
            );
            assertThat(found.items()).extracting("email").contains(created.user().email());
        } finally {
            jdbc.update("DELETE FROM users WHERE id = ?", created.user().id());
        }
    }

    private AdminUserRequest teacherRequest(String password) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return new AdminUserRequest(
            "ana-" + suffix + "@idtc.test",
            "DOC-" + suffix,
            "Ana",
            "Pérez",
            "iDTC",
            UserStatus.ACTIVE,
            "es-UY",
            "TEACHER",
            password
        );
    }
}
