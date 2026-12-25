package com.classlens.web;

import com.classlens.common.ApiException;
import com.classlens.dto.Dtos;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final JdbcTemplate jdbc;

    public AuthController(
            AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository,
            JdbcTemplate jdbc
    ) {
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.jdbc = jdbc;
    }

    @PostMapping("/login")
    public Dtos.MeResponse login(
            @RequestBody Dtos.LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        if (request == null || request.username() == null || request.password() == null) {
            throw ApiException.badRequest("INVALID_LOGIN_REQUEST", "username 和 password 必填");
        }
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password())
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
        return currentUser(authentication.getName());
    }

    @GetMapping("/me")
    public Dtos.MeResponse me(Authentication authentication) {
        return currentUser(authentication.getName());
    }

    private Dtos.MeResponse currentUser(String username) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT username, display_name, teacher_id, role FROM app_user WHERE username = ?",
                username
        );
        if (rows.isEmpty()) {
            throw ApiException.unauthorized("UNKNOWN_USER", "当前账号不存在");
        }
        Map<String, Object> row = rows.get(0);
        Number teacherId = (Number) row.get("teacher_id");
        return new Dtos.MeResponse(
                String.valueOf(row.get("username")),
                String.valueOf(row.get("display_name")),
                teacherId == null ? null : teacherId.longValue(),
                String.valueOf(row.get("role"))
        );
    }
}
