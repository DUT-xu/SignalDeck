package com.hui.signaldeck;

import com.hui.signaldeck.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@TestPropertySource("classpath:market-test.properties")
class SignalDeckApplicationTests {

    @Test
    void userMapperCanQueryLocalSchema(@Autowired UserMapper mapper) {
        assertTrue(mapper.selectAll().isEmpty());
    }

}
