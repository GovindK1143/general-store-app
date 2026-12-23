package com.employeeauth.dto;

public record InternalEmployeeAccountResponse(

        Long employeeAccountId,

        String name,

        String email,

        String role,

        String accountStatus

) {
}
