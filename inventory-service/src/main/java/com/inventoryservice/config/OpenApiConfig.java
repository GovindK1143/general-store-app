
package com.inventoryservice.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.info.Contact;

@Configuration
@OpenAPIDefinition(
        info = @Info(
                title = "QuickMart Inventory Service API",
                version = "1.0.0",
                description = """
                        Store-wise inventory management for QuickMart.

                        Supports stock adjustments, stock availability,
                        inventory reservations, reservation commitment,
                        reservation release and inventory audit operations.
                        """,
                contact = @Contact(
                        name = "QuickMart Development Team"
                )
        )
)
public class OpenApiConfig {
}
