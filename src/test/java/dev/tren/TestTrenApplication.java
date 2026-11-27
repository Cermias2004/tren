package dev.tren;

import org.springframework.boot.SpringApplication;

public class TestTrenApplication {

	public static void main(String[] args) {
		SpringApplication.from(TrenApplication::main).with(TestcontainersConfiguration.class).run(args);
	}

}
