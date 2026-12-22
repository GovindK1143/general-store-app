package com.employeeauth.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class EmployeePrincipal {

    private Long employeeAccountId;

    private String email;

    private String role;
}
