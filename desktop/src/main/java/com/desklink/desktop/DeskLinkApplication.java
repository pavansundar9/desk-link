package com.desklink.desktop;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
public class DeskLinkApplication {

    /** Injected so tests can control time. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}