package com.concertticketing.booking.seed;

import com.concertticketing.booking.service.SeedService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** local profilinde açılışta seed çalıştırır; {@code seed.exit-after-run=true} ise (make seed) sonra çıkar. */
@Component
@Profile("local")
public class SeedRunner implements ApplicationRunner {

    private final SeedService seedService;
    private final ApplicationContext context;
    private final boolean exitAfterRun;

    public SeedRunner(SeedService seedService, ApplicationContext context,
                      @Value("${seed.exit-after-run:false}") boolean exitAfterRun) {
        this.seedService = seedService;
        this.context = context;
        this.exitAfterRun = exitAfterRun;
    }

    @Override
    public void run(ApplicationArguments args) {
        seedService.seed();
        if (exitAfterRun) {
            System.exit(SpringApplication.exit(context));
        }
    }
}
