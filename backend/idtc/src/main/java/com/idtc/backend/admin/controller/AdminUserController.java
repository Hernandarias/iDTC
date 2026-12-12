package com.idtc.backend.admin.controller;

import com.idtc.backend.admin.dto.AdminUserRequest;
import com.idtc.backend.admin.dto.AdminUserResponse;
import com.idtc.backend.admin.dto.AdminUserSearchField;
import com.idtc.backend.admin.dto.AdminUserSortField;
import com.idtc.backend.admin.dto.CreatedUserResponse;
import com.idtc.backend.admin.dto.TemporaryPasswordResponse;
import com.idtc.backend.admin.dto.UserStatusRequest;
import com.idtc.backend.admin.service.AdminUserService;
import com.idtc.backend.auth.entity.UserStatus;
import com.idtc.backend.shared.api.PageResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping
    public PageResponse<AdminUserResponse> list(
        @RequestParam(required = false) String search,
        @RequestParam(defaultValue = "ANY") AdminUserSearchField searchField,
        @RequestParam(required = false) String role,
        @RequestParam(required = false) UserStatus status,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "10") int size,
        @RequestParam(defaultValue = "USER") AdminUserSortField sortBy,
        @RequestParam(defaultValue = "ASC") String sortDir
    ) {
        return adminUserService.list(search, searchField, role, status, page, size, sortBy, sortDir);
    }

    @PostMapping
    public CreatedUserResponse create(@Valid @RequestBody AdminUserRequest request) {
        return adminUserService.create(request);
    }

    @PutMapping("/{id}")
    public AdminUserResponse update(@PathVariable Long id, @Valid @RequestBody AdminUserRequest request) {
        return adminUserService.update(id, request);
    }

    @PatchMapping("/{id}/status")
    public AdminUserResponse changeStatus(
        @PathVariable Long id,
        @Valid @RequestBody UserStatusRequest request
    ) {
        return adminUserService.changeStatus(id, request.status());
    }

    @PostMapping("/{id}/reset-password")
    public TemporaryPasswordResponse resetPassword(@PathVariable Long id) {
        return adminUserService.resetPassword(id);
    }
}
