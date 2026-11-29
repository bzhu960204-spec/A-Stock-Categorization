package com.stockcard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(proxyBeanMethods = false)
public class StockClassifierApplication {
    public static void main(String[] args) {
        SpringApplication.run(StockClassifierApplication.class, args);
    }
}
