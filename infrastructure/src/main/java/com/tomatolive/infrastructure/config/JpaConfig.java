package com.tomatolive.infrastructure.config;

import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * JPA configuration: enables auditing and scans all modules for entities and repositories.
 * The base packages cover every module that will define JPA entities.
 */
@Configuration
@EnableJpaAuditing
@EnableJpaRepositories(basePackages = "com.tomatolive")
@EntityScan(basePackages = "com.tomatolive")
public class JpaConfig {
}
