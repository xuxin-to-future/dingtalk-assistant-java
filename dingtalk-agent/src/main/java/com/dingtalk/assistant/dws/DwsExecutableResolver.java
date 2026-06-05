package com.dingtalk.assistant.dws;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Resolves dws executable for {@link ProcessBuilder}.
 * On Windows, {@code dws} alone fails (CreateProcess error=2); need {@code dws.cmd} or full path.
 */
@Slf4j
final class DwsExecutableResolver {

    private DwsExecutableResolver() {
    }

    static String resolve(String configuredPath) {
        if (configuredPath == null || configuredPath.trim().isEmpty()) {
            configuredPath = "dws";
        }
        String trimmed = configuredPath.trim();
        List<String> candidates = new ArrayList<>();
        candidates.add(trimmed);
        if (isWindows()) {
            if (!trimmed.toLowerCase().endsWith(".cmd") && !trimmed.toLowerCase().endsWith(".bat")) {
                candidates.add(trimmed + ".cmd");
                candidates.add(trimmed + ".bat");
            }
            String appData = System.getenv("APPDATA");
            if (appData != null) {
                candidates.add(appData + "\\npm\\dws.cmd");
            }
            String localAppData = System.getenv("LOCALAPPDATA");
            if (localAppData != null) {
                candidates.add(localAppData + "\\npm\\dws.cmd");
            }
        }
        for (String c : candidates) {
            if (isRunnableFile(c)) {
                if (!c.equals(trimmed)) {
                    log.info("Resolved dws executable: {} -> {}", trimmed, c);
                }
                return c;
            }
        }
        return trimmed;
    }

    private static boolean isRunnableFile(String path) {
        try {
            Path p = Paths.get(path);
            if (Files.isRegularFile(p)) {
                return true;
            }
            File f = p.toFile();
            return f.isFile();
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase().contains("win");
    }
}
