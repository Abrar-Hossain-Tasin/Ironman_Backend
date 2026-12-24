package com.ironman;

import com.ironman.config.ProductionEnvironmentValidator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableJpaAuditing
@EnableAsync
@EnableScheduling
// AuthService signs people in. Without this line Spring would invent a user with a password in the log.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class IronmanApplication {
  public static void main(String[] args) {
    SpringApplication app = new SpringApplication(IronmanApplication.class);
    app.addInitializers(context ->
        ProductionEnvironmentValidator.validate(context.getEnvironment()));
    app.run(args);
  }
}
