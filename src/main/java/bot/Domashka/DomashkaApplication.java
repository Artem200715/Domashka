package bot.Domashka;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "bot")
@EntityScan(basePackages = "bot.db")
@EnableJpaRepositories(basePackages = "bot.db")
@EnableAsync
@EnableScheduling
public class DomashkaApplication {

    public static void main(String[] args) {
        SpringApplication.run(DomashkaApplication.class, args);
    }
}
