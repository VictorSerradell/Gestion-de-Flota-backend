package com.company.flota.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * El reloj de los servicios que deciden según la hora del día (alertas y recordatorios). La JVM va en Europe/Madrid
 * (lo fija el Dockerfile), así que «hoy» y «las 20:00» son los del cuadrante; en los tests se sustituye por uno fijo.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
