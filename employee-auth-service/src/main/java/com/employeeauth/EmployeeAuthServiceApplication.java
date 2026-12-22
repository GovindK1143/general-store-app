package com.employeeauth;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class EmployeeAuthServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(
                EmployeeAuthServiceApplication.class,
                args
        );
    }
}
