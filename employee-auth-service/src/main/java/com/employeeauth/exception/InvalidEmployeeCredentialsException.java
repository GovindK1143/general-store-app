package com.employeeauth.exception;

public class InvalidEmployeeCredentialsException
        extends RuntimeException {

    public InvalidEmployeeCredentialsException() {
        super("Invalid credentials or employee account unavailable");
    }
}
