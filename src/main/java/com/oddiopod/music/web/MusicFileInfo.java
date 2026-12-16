package com.oddiopod.music.web;

import java.time.Instant;

/** One entry in {@code GET /api/v1/files}. */
public record MusicFileInfo(String name, long sizeBytes, String contentType, Instant lastModified,
		String downloadUrl) {
}
