package com.hui.signaldeck.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ConfigurationIsolationTest {
    private StandardEnvironment load(Path folder, Map<String,Object> overrides) {
        var env = new StandardEnvironment();
        var sources = env.getPropertySources();
        sources.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        sources.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        sources.addFirst(new MapPropertySource("location", Map.of("spring.config.location",
                "classpath:/," + folder.toUri())));
        sources.addFirst(new MapPropertySource("runtime", overrides));
        ConfigDataEnvironmentPostProcessor.applyTo(env);
        return env;
    }

    @Test void packagedDefaultsAndExternalProfile(@TempDir Path folder) throws Exception {
        var initial = load(folder, Map.of());
        assertEquals("false", initial.getProperty("ai.deepseek.enabled"));
        assertEquals("false", initial.getProperty("fuyao.enabled"));
        assertTrue(initial.getRequiredProperty("ai.deepseek.api-key").isEmpty());
        assertTrue(initial.getRequiredProperty("fuyao.api-key").isEmpty());

        Files.writeString(folder.resolve("application.yml"), "spring.profiles.default: local");
        Files.writeString(folder.resolve("application-local.yml"), """
                FUYAO_API_KEY: demo-fuyao
                DEEPSEEK_API_KEY: demo-model
                ai.deepseek.enabled: ${AI_ENABLED:true}
                fuyao.enabled: ${FUYAO_ENABLED:true}
                """);
        var local = load(folder, Map.of());
        assertEquals("true", local.getProperty("ai.deepseek.enabled"));
        assertEquals("demo-fuyao", local.getProperty("fuyao.api-key"));
        assertEquals("demo-model", local.getProperty("ai.deepseek.api-key"));
        var changed = load(folder, Map.of("DEEPSEEK_API_KEY","replacement","AI_ENABLED","false"));
        assertEquals("replacement", changed.getProperty("ai.deepseek.api-key"));
        assertEquals("false", changed.getProperty("ai.deepseek.enabled"));
    }
}
