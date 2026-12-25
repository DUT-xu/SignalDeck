package com.hui.signaldeck;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.mybatis.spring.annotation.MapperScan;

import java.util.HashMap;
import java.util.Map;

@SpringBootApplication
@MapperScan("com.hui.signaldeck.mapper")
public class SignalDeckApplication {

    public static void main(String[] args) {
        SpringApplication.run(SignalDeckApplication.class, args);
    }
}
