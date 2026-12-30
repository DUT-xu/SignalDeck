package com.hui.signaldeck.controller;

import com.hui.signaldeck.exception.BusinessException;
import com.hui.signaldeck.integration.fuyao.FuyaoClient;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.service.impl.MarketServiceImpl;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MarketControllerTest {
    @Test void disabledModuleAndUserIsolation() {
        var controller = new MarketController(new MarketServiceImpl(new FuyaoClient(false, ""), 15));
        try {
            User user = User.builder().id(1L).build();
            assertEquals(40100, assertThrows(BusinessException.class,
                    () -> controller.constituents(null, "000300.SH")).getCode());
            var error = assertThrows(BusinessException.class, () -> controller.overview(user));
            assertEquals(50001, error.getCode());
            assertEquals("行情暂时不可用，请稍后重试。", error.getMessage());
            for (int i = 1; i < 60; i++) {
                assertEquals(40000, assertThrows(BusinessException.class,
                        () -> controller.quotes(user, "")).getCode());
            }
            assertEquals(50001, assertThrows(BusinessException.class,
                    () -> controller.quotes(user, "")).getCode());
            User other = User.builder().id(2L).build();
            assertEquals(40000, assertThrows(BusinessException.class,
                    () -> controller.constituents(other, "000001.SH")).getCode());
            assertEquals(40000, assertThrows(BusinessException.class,
                    () -> controller.quotes(other, "")).getCode());
        } finally {
            controller.close();
        }
    }
}
