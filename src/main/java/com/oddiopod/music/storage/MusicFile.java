package com.oddiopod.music.storage;

import java.nio.file.Path;
import java.time.Instant;

import org.springframework.http.MediaType;

/** A music file on disk that is safe to serve. */
public record MusicFile(String name, Path path, long sizeBytes, Instant lastModified, MediaType contentType) {
}
