package com.bridgelabz.payledger.service;

import com.bridgelabz.payledger.config.StatementProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/**
 * Persists and reads generated account statement artifacts with strict path-traversal checks.
 */
@Service
public class StatementStorageService {

    private final Path storageRoot;

    public StatementStorageService(StatementProperties properties) {
        this.storageRoot = Paths.get(properties.resolvedStorageDir()).toAbsolutePath().normalize();
    }

    public String save(String filename, byte[] content) {
        try {
            Files.createDirectories(storageRoot);
            Path target = resolveSafePath(filename);
            Files.write(target, content);
            return filename;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to persist generated statement artifact", ex);
        }
    }

    public Optional<byte[]> readIfPresent(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return Optional.empty();
        }
        Path target = resolveSafePath(storageKey);
        if (!Files.isRegularFile(target)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(target));
        } catch (IOException ex) {
            return Optional.empty();
        }
    }

    private Path resolveSafePath(String filename) {
        Path resolved = storageRoot.resolve(filename).normalize();
        if (!resolved.startsWith(storageRoot)) {
            throw new IllegalArgumentException("Invalid statement storage key");
        }
        return resolved;
    }
}
