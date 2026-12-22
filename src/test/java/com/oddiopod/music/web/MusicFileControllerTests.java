package com.oddiopod.music.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Random;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.oddiopod.music.support.TestPki;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
class MusicFileControllerTests {

	private static final int SIZE = 10_000;

	private static final byte[] SONG = randomBytes(SIZE);

	private static final Path ROOT = createTempDir();

	private static final Path MUSIC_DIR = ROOT.resolve("music");

	private static final Path OUTSIDE_DIR = ROOT.resolve("outside");

	@DynamicPropertySource
	static void musicDir(DynamicPropertyRegistry registry) throws IOException {
		Files.createDirectories(MUSIC_DIR);
		Files.createDirectories(OUTSIDE_DIR);
		Files.write(MUSIC_DIR.resolve("song.mp3"), SONG);
		Files.write(MUSIC_DIR.resolve("My Song (Live).flac"), "flac-data".getBytes(StandardCharsets.UTF_8));
		Files.writeString(MUSIC_DIR.resolve("notes.txt"), "not music");
		Files.writeString(OUTSIDE_DIR.resolve("secret.mp3"), "outside the music folder");
		Files.createSymbolicLink(MUSIC_DIR.resolve("escape.mp3"), OUTSIDE_DIR.resolve("secret.mp3"));
		registry.add("music.storage.dir", MUSIC_DIR::toString);
		TestPki.register(registry);
	}

	@AfterAll
	static void cleanUp() throws IOException {
		try (Stream<Path> paths = Files.walk(ROOT)) {
			paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
	}

	@Autowired
	private WebApplicationContext context;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		// These tests are about downloads, so every request runs as an authenticated pod. How a
		// certificate becomes ROLE_DEVICE is tested in OnboardingFlowTests.
		this.mvc = MockMvcBuilders.webAppContextSetup(this.context)
			.apply(springSecurity())
			.defaultRequest(get("/").with(user("esp32-a4cf1289b01c").roles("DEVICE")))
			.build();
	}

	@Test
	void listsOnlyMusicFilesInsideTheFolder() throws Exception {
		this.mvc.perform(get("/api/v1/files"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].name").value("My Song (Live).flac"))
			.andExpect(jsonPath("$[0].downloadUrl").value("http://localhost/api/v1/files/My%20Song%20(Live).flac"))
			.andExpect(jsonPath("$[1].name").value("song.mp3"))
			.andExpect(jsonPath("$[1].sizeBytes").value(SIZE))
			.andExpect(jsonPath("$[1].contentType").value("audio/mpeg"));
	}

	@Test
	void downloadsWholeFile() throws Exception {
		MockHttpServletResponse response = this.mvc.perform(get("/api/v1/files/song.mp3"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "audio/mpeg"))
			.andExpect(header().string(HttpHeaders.CONTENT_LENGTH, String.valueOf(SIZE)))
			.andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
					"attachment; filename=\"song.mp3\"; filename*=UTF-8''song.mp3"))
			.andExpect(header().string("X-File-SHA256", sha256(SONG)))
			.andExpect(header().string(HttpHeaders.ETAG, "\"" + sha256(SONG) + "\""))
			.andReturn()
			.getResponse();
		assertThat(response.getContentAsByteArray()).isEqualTo(SONG);
	}

	@Test
	void downloadsOneRange() throws Exception {
		MockHttpServletResponse response = this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=100-4195"))
			.andExpect(status().isPartialContent())
			.andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 100-4195/" + SIZE))
			.andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "4096"))
			.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "audio/mpeg"))
			.andExpect(header().string("X-File-SHA256", sha256(SONG)))
			.andReturn()
			.getResponse();
		assertThat(response.getContentAsByteArray()).isEqualTo(Arrays.copyOfRange(SONG, 100, 4196));
	}

	@Test
	void downloadsLastBytesWithSuffixRange() throws Exception {
		MockHttpServletResponse response = this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=-50"))
			.andExpect(status().isPartialContent())
			.andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 9950-9999/" + SIZE))
			.andReturn()
			.getResponse();
		assertThat(response.getContentAsByteArray()).isEqualTo(Arrays.copyOfRange(SONG, SIZE - 50, SIZE));
	}

	@Test
	void downloadsSeveralRangesAsMultipartByteranges() throws Exception {
		MockHttpServletResponse response = this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=0-9,20-29"))
			.andExpect(status().isPartialContent())
			.andReturn()
			.getResponse();

		String contentType = response.getContentType();
		assertThat(contentType).startsWith("multipart/byteranges; boundary=");
		String boundary = contentType.substring(contentType.indexOf("boundary=") + "boundary=".length());

		String body = new String(response.getContentAsByteArray(), StandardCharsets.ISO_8859_1);
		String[] parts = body.split("--" + boundary);
		// preamble, part 1, part 2, closing "--"
		assertThat(parts).hasSize(4);
		assertPart(parts[1], "bytes 0-9/" + SIZE, Arrays.copyOfRange(SONG, 0, 10));
		assertPart(parts[2], "bytes 20-29/" + SIZE, Arrays.copyOfRange(SONG, 20, 30));
		assertThat(parts[3].trim()).isEqualTo("--");
	}

	@Test
	void rejectsRangeOutsideFileWithEmpty416() throws Exception {
		MockHttpServletResponse response = this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=20000-"))
			.andExpect(status().isRequestedRangeNotSatisfiable())
			.andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */" + SIZE))
			.andReturn()
			.getResponse();
		assertThat(response.getContentAsByteArray()).isEmpty();
	}

	@Test
	void rejectsMalformedRange() throws Exception {
		this.mvc.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=abc"))
			.andExpect(status().isRequestedRangeNotSatisfiable());
	}

	@Test
	void sendsWholeFileWhenIfRangeIsStale() throws Exception {
		MockHttpServletResponse response = this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=0-9")
				.header(HttpHeaders.IF_RANGE, "\"some-old-version\""))
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist(HttpHeaders.CONTENT_RANGE))
			.andReturn()
			.getResponse();
		assertThat(response.getContentAsByteArray()).isEqualTo(SONG);
	}

	@Test
	void sendsRangeWhenIfRangeMatches() throws Exception {
		this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.RANGE, "bytes=0-9")
				.header(HttpHeaders.IF_RANGE, "\"" + sha256(SONG) + "\""))
			.andExpect(status().isPartialContent())
			.andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-9/" + SIZE));
	}

	@Test
	void answersNotModifiedForMatchingEtag() throws Exception {
		this.mvc
			.perform(get("/api/v1/files/song.mp3").header(HttpHeaders.IF_NONE_MATCH, "\"" + sha256(SONG) + "\""))
			.andExpect(status().isNotModified());
	}

	@Test
	void headReturnsHeadersOnly() throws Exception {
		this.mvc.perform(head("/api/v1/files/song.mp3"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_LENGTH, String.valueOf(SIZE)))
			.andExpect(header().string("X-File-SHA256", sha256(SONG)));
	}

	@Test
	void servesNamesWithSpacesAndEncodesThemInContentDisposition() throws Exception {
		MockHttpServletResponse response = this.mvc.perform(get("/api/v1/files/My Song (Live).flac"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "audio/x-flac"))
			.andReturn()
			.getResponse();
		assertThat(response.getHeader(HttpHeaders.CONTENT_DISPOSITION))
			.contains("filename*=UTF-8''My%20Song%20%28Live%29.flac");
		assertThat(response.getContentAsString()).isEqualTo("flac-data");
	}

	@Test
	void returns404ForMissingFile() throws Exception {
		this.mvc.perform(get("/api/v1/files/missing.mp3"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.title").value("Music file not found"));
	}

	@Test
	void refusesSymlinkPointingOutsideTheFolder() throws Exception {
		this.mvc.perform(get("/api/v1/files/escape.mp3")).andExpect(status().isNotFound());
	}

	@Test
	void refusesFileTypesThatAreNotMusic() throws Exception {
		this.mvc.perform(get("/api/v1/files/notes.txt"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.title").value("Invalid file name"));
	}

	private static void assertPart(String part, String expectedContentRange, byte[] expectedBytes) {
		int headerEnd = part.indexOf("\r\n\r\n");
		String partHeaders = part.substring(0, headerEnd);
		assertThat(partHeaders).contains("Content-Type: audio/mpeg");
		assertThat(partHeaders).contains("Content-Range: " + expectedContentRange);
		String data = part.substring(headerEnd + 4, headerEnd + 4 + expectedBytes.length);
		assertThat(data.getBytes(StandardCharsets.ISO_8859_1)).isEqualTo(expectedBytes);
	}

	private static byte[] randomBytes(int size) {
		byte[] bytes = new byte[size];
		new Random(42).nextBytes(bytes);
		return bytes;
	}

	private static String sha256(byte[] bytes) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static Path createTempDir() {
		try {
			// Real path, so /tmp vs /private/tmp on macOS does not matter.
			return Files.createTempDirectory("music-server-test").toRealPath();
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
