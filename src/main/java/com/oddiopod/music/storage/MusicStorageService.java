package com.oddiopod.music.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;

/**
 * Reads music files from the folder set by {@code music.storage.dir}.
 * <p>
 * Every lookup is confined to that folder: names with path separators, {@code ..}, or
 * symlinks that point outside the folder are refused.
 */
@Service
public class MusicStorageService {

	private static final Logger log = LoggerFactory.getLogger(MusicStorageService.class);

	private final Path baseDir;

	private final Set<String> allowedExtensions;

	private final ConcurrentMap<Path, CachedHash> hashCache = new ConcurrentHashMap<>();

	public MusicStorageService(MusicStorageProperties properties) {
		Path configured = properties.dir().toAbsolutePath().normalize();
		if (!Files.isDirectory(configured)) {
			throw new IllegalStateException("Music folder " + configured + " does not exist or is not a folder. "
					+ "Set it with the MUSIC_DIR env variable or --music.storage.dir=<path>.");
		}
		if (!Files.isReadable(configured)) {
			throw new IllegalStateException("Music folder " + configured + " is not readable by the server.");
		}
		try {
			this.baseDir = configured.toRealPath();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot resolve music folder " + configured, ex);
		}
		this.allowedExtensions = properties.allowedExtensions()
			.stream()
			.map(ext -> ext.toLowerCase(Locale.ROOT).replaceFirst("^\\.", ""))
			.collect(Collectors.toUnmodifiableSet());
		log.info("Serving music files from {} (extensions: {})", this.baseDir, this.allowedExtensions);
	}

	public Path baseDir() {
		return this.baseDir;
	}

	/**
	 * Music files directly inside the folder, sorted by name. Uses the same checks as
	 * {@link #get(String)}, so everything listed can also be downloaded.
	 */
	public List<MusicFile> list() {
		try (Stream<Path> entries = Files.list(this.baseDir)) {
			return entries.map(p -> p.getFileName().toString())
				.filter(this::hasAllowedExtension)
				.sorted()
				.flatMap(name -> {
					try {
						return Stream.of(get(name));
					}
					catch (MusicFileNotFoundException | InvalidFileNameException ex) {
						return Stream.empty();
					}
				})
				.toList();
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot list music folder " + this.baseDir, ex);
		}
	}

	/**
	 * Looks up one file by its plain name (no folders).
	 * @throws InvalidFileNameException if the name is unsafe or its extension is not allowed
	 * @throws MusicFileNotFoundException if no such file exists in the folder
	 */
	public MusicFile get(String fileName) {
		return toMusicFile(resolve(fileName));
	}

	/**
	 * Lower-case hex SHA-256 of the whole file. Cached per file and recomputed only when the
	 * file's size or modified time changes.
	 */
	public String sha256(MusicFile file) {
		CachedHash cached = this.hashCache.get(file.path());
		if (cached != null && cached.matches(file)) {
			return cached.sha256();
		}
		String hex = computeSha256(file.path());
		this.hashCache.put(file.path(), new CachedHash(file.sizeBytes(), file.lastModified().toEpochMilli(), hex));
		return hex;
	}

	Path resolve(String fileName) {
		if (fileName == null || fileName.isBlank()) {
			throw new InvalidFileNameException("File name is empty.");
		}
		if (fileName.contains("/") || fileName.contains("\\") || fileName.indexOf('\0') >= 0
				|| fileName.equals(".") || fileName.equals("..")) {
			throw new InvalidFileNameException("File name must be a plain name without folders: " + fileName);
		}
		if (!hasAllowedExtension(fileName)) {
			throw new InvalidFileNameException("File type is not allowed: " + fileName);
		}
		Path candidate = this.baseDir.resolve(fileName).normalize();
		if (!this.baseDir.equals(candidate.getParent())) {
			throw new InvalidFileNameException("File name must be a plain name without folders: " + fileName);
		}
		Path real;
		try {
			real = candidate.toRealPath();
		}
		catch (NoSuchFileException ex) {
			throw new MusicFileNotFoundException(fileName);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot read " + candidate, ex);
		}
		// A symlink inside the folder must not lead to a file outside it.
		if (!real.startsWith(this.baseDir) || !Files.isRegularFile(real)) {
			throw new MusicFileNotFoundException(fileName);
		}
		return real;
	}

	private boolean hasAllowedExtension(String fileName) {
		int dot = fileName.lastIndexOf('.');
		return dot > 0 && dot < fileName.length() - 1
				&& this.allowedExtensions.contains(fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
	}

	private MusicFile toMusicFile(Path path) {
		try {
			BasicFileAttributes attrs = Files.readAttributes(path, BasicFileAttributes.class);
			String name = path.getFileName().toString();
			MediaType type = MediaTypeFactory.getMediaType(name).orElse(MediaType.APPLICATION_OCTET_STREAM);
			return new MusicFile(name, path, attrs.size(), attrs.lastModifiedTime().toInstant(), type);
		}
		catch (NoSuchFileException ex) {
			throw new MusicFileNotFoundException(path.getFileName().toString());
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot read " + path, ex);
		}
	}

	private static String computeSha256(Path path) {
		try (InputStream in = Files.newInputStream(path)) {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[64 * 1024];
			int read;
			while ((read = in.read(buffer)) != -1) {
				digest.update(buffer, 0, read);
			}
			return HexFormat.of().formatHex(digest.digest());
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot hash " + path, ex);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

	private record CachedHash(long sizeBytes, long lastModifiedMillis, String sha256) {

		boolean matches(MusicFile file) {
			return this.sizeBytes == file.sizeBytes() && this.lastModifiedMillis == file.lastModified().toEpochMilli();
		}

	}

}
