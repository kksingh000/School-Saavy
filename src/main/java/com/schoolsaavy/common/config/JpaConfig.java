package com.schoolsaavy.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * Enables {@code @CreatedDate}/{@code @LastModifiedDate} population, which
 * reproduces Eloquent's automatic maintenance of {@code created_at} and
 * {@code updated_at}.
 */
@Configuration
@EnableJpaAuditing
public class JpaConfig {
}
