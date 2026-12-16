package com.oddiopod.music.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class MusicStorageServiceTests {

	@TempDir
	Path dir;

	private MusicStorageService service() {
		return new MusicStorageService(new MusicStorageProperties(this.dir, Set.of("mp3", ".FLAC")));
	}

	@Test
	void refusesToStartWhenFolderIsMissing() {
		Path missing = this.dir.resolve("nope");
		assertThatIllegalStateException()
			.isThrownBy(() -> new MusicStorageService(new MusicStorageProperties(missing, Set.of("mp3"))))
			.withMessageContaining("does not exist")
			.withMessageContaining("MUSIC_DIR");
	}

	@Test
	void refusesToStartWhenPathIsAFile() throws IOException {
		Path file = Files.writeString(this.dir.resolve("file.mp3"), "x");
		assertThatIllegalStateException()
			.isThrownBy(() -> new MusicStorageService(new MusicStorageProperties(file, Set.of("mp3"))));
	}

	@ParameterizedTest
	@ValueSource(strings = { "../secret.mp3", "..\\secret.mp3", "sub/song.mp3", "..", ".", " ", "song", "song.",
			"song.exe", "song.mp3\0.txt" })
	void rejectsUnsafeOrUnsupportedNames(String name) {
		assertThatExceptionOfType(InvalidFileNameException.class).isThrownBy(() -> service().get(name));
	}

	@Test
	void normalisesConfiguredExtensions() throws IOException {
		Files.writeString(this.dir.resolve("track.flac"), "x");
		assertThat(service().get("track.flac").name()).isEqualTo("track.flac");
	}

	@Test
	void recomputesHashWhenFileChanges() throws IOException {
		Path song = Files.writeString(this.dir.resolve("song.mp3"), "first");
		MusicStorageService service = service();
		String first = service.sha256(service.get("song.mp3"));
		assertThat(service.sha256(service.get("song.mp3"))).isEqualTo(first);

		Files.writeString(song, "second version");
		assertThat(service.sha256(service.get("song.mp3"))).isNotEqualTo(first);
	}

}
