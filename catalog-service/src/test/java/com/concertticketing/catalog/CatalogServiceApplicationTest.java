package com.concertticketing.catalog;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class CatalogServiceApplicationTest {

    @Test
    void contextLoadsWithoutConfigServerAndEureka() {
    }
}
