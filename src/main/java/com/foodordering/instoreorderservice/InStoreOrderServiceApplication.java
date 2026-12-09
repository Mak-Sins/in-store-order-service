package com.foodordering.instoreorderservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class InStoreOrderServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(InStoreOrderServiceApplication.class, args);
	}
}
