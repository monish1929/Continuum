package continuum.coordinator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class CoordinatorApplication {

    public static void main(String[] args) {

        SpringApplication application =
                new SpringApplication(
                        CoordinatorApplication.class
                );

        application.setAdditionalProfiles("coordinator");

        application.run(args);
    }
}
