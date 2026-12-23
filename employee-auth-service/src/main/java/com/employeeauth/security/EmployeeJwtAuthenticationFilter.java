package com.employeeauth.security;

import java.io.IOException;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.employeeauth.dto.EmployeePrincipal;
import com.employeeauth.model.EmployeeRole;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class EmployeeJwtAuthenticationFilter extends OncePerRequestFilter {

    private final EmployeeJwtService jwtService;

    public EmployeeJwtAuthenticationFilter(EmployeeJwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {

        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = authorization.substring(7).trim();
        try {
            if (token.isBlank()) {
                throw new IllegalArgumentException("Employee JWT is empty");
            }

            Claims claims = jwtService.parseAndValidate(token);
            Number accountId = claims.get("employeeAccountId", Number.class);
            String email = claims.getSubject();
            String role = claims.get("role", String.class);

            if (accountId == null || accountId.longValue() <= 0
                    || email == null || email.isBlank()
                    || !isSupportedRole(role)) {
                throw new IllegalArgumentException("Invalid employee JWT claims");
            }

            EmployeePrincipal principal = new EmployeePrincipal(
                    accountId.longValue(), email, role);

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            principal,
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + role)));

            SecurityContextHolder.getContext().setAuthentication(authentication);
        } catch (Exception exception) {
            SecurityContextHolder.clearContext();
            response.sendError(
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "Invalid or expired employee token");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isSupportedRole(String role) {
        if (role == null) {
            return false;
        }
        try {
            EmployeeRole.valueOf(role);
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
