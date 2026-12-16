package com.oddiopod.music;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class MusicServerApplication {
	public static void main(String[] args) {
		SpringApplication.run(MusicServerApplication.class, args);
	}

}
