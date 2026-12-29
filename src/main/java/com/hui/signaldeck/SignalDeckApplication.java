package com.hui.signaldeck;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.hui.signaldeck.mapper")
public class SignalDeckApplication {

    public static void main(String[] args) {
        SpringApplication.run(SignalDeckApplication.class, args);
    }
}