package com.grandbear;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.EnableAspectJAutoProxy;

@EnableAspectJAutoProxy(exposeProxy = true)
@MapperScan("com.grandbear.mapper")
@SpringBootApplication
public class SportspotApplication {
    public static void main(String[] args) {
        SpringApplication.run(SportspotApplication.class, args);
    }
}
