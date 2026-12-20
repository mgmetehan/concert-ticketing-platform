package com.concertticketing.common.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class InternalTokenInterceptorTest {

    @RestController
    static class Ctl {
        @GetMapping("/internal/ping")
        String internal() {
            return "pong";
        }

        @GetMapping("/public/ping")
        String open() {
            return "pong";
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Ctl())
            .setControllerAdvice(new GlobalExceptionHandler())
            .addMappedInterceptors(new String[]{"/internal/**"}, new InternalTokenInterceptor("s3cret"))
            .build();

    @Test
    void internalPathNeedsTheToken() throws Exception {
        mvc.perform(get("/internal/ping")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/ping").header("X-Internal-Token", "wrong")).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/ping").header("X-Internal-Token", "s3cret")).andExpect(status().isOk());
    }

    @Test
    void otherPathsAreOpen() throws Exception {
        mvc.perform(get("/public/ping")).andExpect(status().isOk());
    }
}
