package com.oddiopod.music.storage;

import java.nio.file.Path;
import java.util.Set;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Where music files live. Bound from {@code music.storage.*}; see application.properties
 * for the ways to set {@code dir} when the server starts (env variable or command line).
 *
 * @param dir               folder holding the music files
 * @param allowedExtensions file extensions (lower case, no dot) that may be listed and served
 */
@Validated
@ConfigurationProperties(prefix = "music.storage")
public record MusicStorageProperties(
		@NotNull Path dir,
		@NotEmpty @DefaultValue({ "mp3", "wav", "flac", "aac", "m4a", "ogg", "opus" }) Set<String> allowedExtensions) {
}
