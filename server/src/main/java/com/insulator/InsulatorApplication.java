package com.insulator;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@MapperScan(basePackages = "com.insulator", annotationClass = org.apache.ibatis.annotations.Mapper.class)
@EnableScheduling
public class InsulatorApplication {
    public static void main(String[] args) {
        SpringApplication.run(InsulatorApplication.class, args);
    }
}
