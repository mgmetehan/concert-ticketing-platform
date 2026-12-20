package com.concertticketing.common.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.concertticketing.common.exception.ConflictException;
import com.concertticketing.common.exception.GoneException;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.exception.ValidationException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    @RestController
    static class Boom {
        @GetMapping("/conflict")
        void conflict() {
            throw new ConflictException("taken", Map.of("unavailableSeatIds", List.of(1, 2)));
        }

        @GetMapping("/gone")
        void gone() {
            throw new GoneException("expired");
        }

        @GetMapping("/invalid")
        void invalid() {
            throw new ValidationException("too many seats");
        }

        @GetMapping("/unauthorized")
        void unauthorized() {
            throw new UnauthorizedException("no token");
        }

        @org.springframework.web.bind.annotation.PostMapping("/post-only")
        void postOnly() {
        }

        @GetMapping("/crash")
        void crash() {
            throw new IllegalStateException("secret internals");
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Boom())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void conflictIs409WithDetails() throws Exception {
        mvc.perform(get("/conflict")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("CONFLICT"))
                .andExpect(jsonPath("$.error.details.unavailableSeatIds[1]").value(2));
    }

    @Test
    void goneIs410() throws Exception {
        mvc.perform(get("/gone")).andExpect(status().isGone());
    }

    @Test
    void validationIs422() throws Exception {
        mvc.perform(get("/invalid")).andExpect(status().isUnprocessableContent());
    }

    @Test
    void unauthorizedIs401() throws Exception {
        mvc.perform(get("/unauthorized")).andExpect(status().isUnauthorized());
    }

    @Test
    void springMvcErrorsKeepTheirStatusInsideTheEnvelope() throws Exception {
        mvc.perform(get("/post-only")).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.success").value(false));
        mvc.perform(get("/does-not-exist")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOT_FOUND"));
    }

    @Test
    void unexpectedIs500WithoutLeakingMessage() throws Exception {
        mvc.perform(get("/crash")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.message").value("Internal error"));
    }
}
