package io.noron.collector.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;

final class AgentTokenStore {

    private static final Set<PosixFilePermission> OWNER_ONLY_FILE =
            PosixFilePermissions.fromString("rw-------");

    private AgentTokenStore() {
    }

    static String read(Path tokenFile) throws IOException {
        if (!Files.exists(tokenFile)) {
            return null;
        }
        String token = Files.readString(tokenFile, StandardCharsets.UTF_8).trim();
        if (token.isEmpty()) {
            throw new IOException("The collector agent token file is empty: " + tokenFile);
        }
        restrictPermissions(tokenFile, OWNER_ONLY_FILE);
        return token;
    }

    static void write(Path tokenFile, String token) throws IOException {
        Path parent = tokenFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try {
            Files.createFile(tokenFile, PosixFilePermissions.asFileAttribute(OWNER_ONLY_FILE));
        } catch (UnsupportedOperationException ignored) {
            Files.createFile(tokenFile);
        }
        Files.writeString(
                tokenFile,
                token + System.lineSeparator(),
                StandardCharsets.UTF_8,
                StandardOpenOption.WRITE);
        restrictPermissions(tokenFile, OWNER_ONLY_FILE);
    }

    private static void restrictPermissions(Path path, Set<PosixFilePermission> permissions) throws IOException {
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException ignored) {
            // Windows protects files through the current user's profile ACL instead.
        }
    }
}
