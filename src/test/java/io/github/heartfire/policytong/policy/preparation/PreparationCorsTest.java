package io.github.heartfire.policytong.policy.preparation;

import io.github.heartfire.policytong.config.CorsConfig;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PreparationCorsTest {
    @Configuration @EnableWebMvc
    static class Web {
        @Bean Probe probe() { return new Probe(); }
    }
    @RestController static class Probe {
        @GetMapping("/probe") String probe() { return "ok"; }
    }

    @Test void credentialedRequestsAreLimitedToExplicitFrontendOrigins() throws Exception {
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(Web.class, CorsConfig.class); context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();
            mvc.perform(get("/probe").header("Origin", "http://127.0.0.1:3000"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://127.0.0.1:3000"))
                    .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
            mvc.perform(get("/probe").header("Origin", "https://unselected.example"))
                    .andExpect(status().isForbidden());
            mvc.perform(options("/probe").header("Origin", "http://localhost:3000")
                            .header("Access-Control-Request-Method", "PATCH").header("Access-Control-Request-Headers", "X-Policy-Request, Content-Type"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));
        }
    }
}
