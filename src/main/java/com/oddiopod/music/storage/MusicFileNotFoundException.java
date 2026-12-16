package com.oddiopod.music.storage;

public class MusicFileNotFoundException extends RuntimeException {

	public MusicFileNotFoundException(String fileName) {
		super("Music file not found: " + fileName);
	}

}
