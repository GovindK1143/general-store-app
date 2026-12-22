package com.employeeauth;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "spring.cloud.bootstrap.enabled=false",
        "spring.cloud.config.import-check.enabled=false",
        "spring.config.import=",

        "spring.datasource.url=jdbc:h2:mem:employeeauth-context;DB_CLOSE_DELAY=-1;MODE=MySQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",

        "spring.jpa.hibernate.ddl-auto=create-drop",

        "eureka.client.enabled=false",

        "employee-auth.jwt.secret=EmployeeAuth-Context-Test-Secret-Only-For-Tests-2026",
        "employee-auth.jwt.issuer=http://localhost:8090",
        "employee-auth.jwt.audience=quickmart-employee",
        "employee-auth.jwt.access-token-expiration-seconds=900",
        "employee-auth.jwt.refresh-token-expiration-seconds=604800"
})
class EmployeeAuthServiceApplicationTests {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void contextLoads() {
        org.junit.jupiter.api.Assertions.assertNotNull(applicationContext);
    }
}
