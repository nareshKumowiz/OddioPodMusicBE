package com.oddiopod.music.web;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.oddiopod.music.storage.MusicFile;
import com.oddiopod.music.storage.MusicStorageService;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Music file download API.
 *
 * <h2>Downloading in parts (HTTP range requests)</h2>
 * Every file can be downloaded whole or in parts:
 * <ul>
 * <li>No {@code Range} header: {@code 200} with the whole file.</li>
 * <li>{@code Range: bytes=0-4095}: {@code 206} with just that part and a {@code Content-Range}
 * header. Lets a client fetch a file in small chunks or resume a broken download.</li>
 * <li>{@code Range: bytes=0-99,500-599}: {@code 206} with a {@code multipart/byteranges} body,
 * one part per range, each with its own {@code Content-Type} and {@code Content-Range}.</li>
 * <li>A range outside the file: {@code 416} with {@code Content-Range: bytes *}{@code /<size>}.</li>
 * <li>{@code If-Range} that no longer matches the file: {@code 200} with the whole file, so a
 * client never stitches together parts of two different versions.</li>
 * </ul>
 * Every response carries {@code X-File-SHA256} (hash of the whole file) and a matching strong
 * {@code ETag}, so the client can check the file after joining the parts.
 */
@RestController
@RequestMapping("/api/v1/files")
public class MusicFileController {

	static final String SHA256_HEADER = "X-File-SHA256";

	private final MusicStorageService storage;

	public MusicFileController(MusicStorageService storage) {
		this.storage = storage;
	}

	@GetMapping
	public List<MusicFileInfo> list() {
		return this.storage.list()
			.stream()
			.map(file -> new MusicFileInfo(file.name(), file.sizeBytes(), file.contentType().toString(),
					file.lastModified(), downloadUrl(file.name())))
			.toList();
	}

	/** Also answers HEAD, which returns the same headers without the body. */
	@GetMapping("/{fileName}")
	public ResponseEntity<Resource> download(@PathVariable String fileName,
			@RequestHeader(name = HttpHeaders.RANGE, required = false) String range,
			@RequestHeader(name = HttpHeaders.IF_RANGE, required = false) String ifRange) {

		MusicFile file = this.storage.get(fileName);
		String sha256 = this.storage.sha256(file);
		String etag = "\"" + sha256 + "\"";

		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(file.contentType());
		headers.setContentDisposition(
				ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build());
		headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
		headers.setETag(etag);
		headers.setLastModified(file.lastModified());
		headers.set(SHA256_HEADER, sha256);

		boolean wantsPart = range != null && ifRangeMatches(ifRange, etag, file);
		if (!wantsPart) {
			// Whole file. InputStreamResource keeps Spring from applying the Range header itself,
			// which matters when If-Range did not match. The stream opens only when the body is
			// written and is closed afterwards.
			headers.setContentLength(file.sizeBytes());
			Resource whole = new InputStreamResource(() -> Files.newInputStream(file.path()));
			return new ResponseEntity<>(whole, headers, HttpStatus.OK);
		}

		Resource resource = new FileSystemResource(file.path());
		try {
			// Checked here so a bad range gets an empty 416. Spring would otherwise send the
			// whole file along with the 416.
			HttpRange.toResourceRegions(HttpRange.parseRanges(range), resource);
		}
		catch (IllegalArgumentException ex) {
			HttpHeaders rejected = new HttpHeaders();
			rejected.set(HttpHeaders.CONTENT_RANGE, "bytes */" + file.sizeBytes());
			rejected.set(HttpHeaders.ACCEPT_RANGES, "bytes");
			return new ResponseEntity<>(rejected, HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE);
		}
		// Spring MVC sees the Range header on a file Resource and turns this into a 206: one range
		// gives a single part with Content-Range, several give a multipart/byteranges body.
		return new ResponseEntity<>(resource, headers, HttpStatus.OK);
	}

	/**
	 * RFC 9110 section 13.1.5: a missing If-Range always matches; otherwise it must equal the
	 * current strong ETag or the exact Last-Modified date.
	 */
	private static boolean ifRangeMatches(String ifRange, String etag, MusicFile file) {
		if (ifRange == null || ifRange.isBlank()) {
			return true;
		}
		String value = ifRange.trim();
		if (value.startsWith("\"") || value.startsWith("W/")) {
			return value.equals(etag);
		}
		try {
			ZonedDateTime date = ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME);
			return date.toInstant().equals(file.lastModified().truncatedTo(ChronoUnit.SECONDS));
		}
		catch (DateTimeParseException ex) {
			return false;
		}
	}

	private static String downloadUrl(String fileName) {
		return ServletUriComponentsBuilder.fromCurrentContextPath()
			.path("/api/v1/files/{fileName}")
			.buildAndExpand(fileName)
			.encode()
			.toUriString();
	}

}
