package ru.alliancegroup.alliancecore;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads the latest stable AllianceCore release into Paper's plugins/update
 * directory. Paper installs the downloaded JAR on the next server restart.
 */
final class AllianceCoreUpdater {
    private static final String RELEASE_API =
            "https://api.github.com/repos/y59wzc447w-bit/AllianceCore/releases/latest";
    private static final String RELEASE_DOWNLOAD_PREFIX =
            "https://github.com/y59wzc447w-bit/AllianceCore/releases/download/";
    private static final long MAX_JAR_BYTES = 32L * 1024L * 1024L;

    private final JavaPlugin plugin;

    AllianceCoreUpdater(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    void checkForUpdates() {
        if (!plugin.getConfig().getBoolean("updates.enabled", true)
                || !plugin.getConfig().getBoolean("updates.check-on-startup", true)) {
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, this::checkAndDownload);
    }

    private void checkAndDownload() {
        Path temporaryFile = null;
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(10))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();

            HttpRequest releaseRequest = HttpRequest.newBuilder(URI.create(RELEASE_API))
                    .timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", "AllianceCore-AutoUpdater")
                    .GET()
                    .build();

            HttpResponse<String> releaseResponse =
                    client.send(releaseRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (releaseResponse.statusCode() != 200) {
                plugin.getLogger().warning("Auto-update: GitHub returned HTTP " + releaseResponse.statusCode()
                        + ". The current plugin version will be kept.");
                return;
            }

            String json = releaseResponse.body();
            String tag = jsonString(json, "tag_name");
            if (tag == null || tag.isBlank()) {
                plugin.getLogger().warning("Auto-update: latest GitHub release has no tag_name.");
                return;
            }

            String latestVersion = tag.replaceFirst("^[vV]", "");
            String currentVersion = plugin.getPluginMeta().getVersion();
            if (compareVersions(latestVersion, currentVersion) <= 0) {
                plugin.getLogger().info("Auto-update: AllianceCore is up to date ("
                        + currentVersion + ").");
                return;
            }

            String assets = jsonArray(json, "assets");
            if (assets == null) {
                plugin.getLogger().warning("Auto-update: the latest release has no assets array.");
                return;
            }

            String downloadUrl = findJarUrl(assets, latestVersion);
            if (downloadUrl == null || !downloadUrl.startsWith(RELEASE_DOWNLOAD_PREFIX)) {
                plugin.getLogger().warning("Auto-update: AllianceCore JAR was not found in release " + tag + ".");
                return;
            }

            URI downloadUri = URI.create(downloadUrl);
            if (!"https".equalsIgnoreCase(downloadUri.getScheme())
                    || !"github.com".equalsIgnoreCase(downloadUri.getHost())) {
                plugin.getLogger().warning("Auto-update: rejected an unexpected download host.");
                return;
            }

            HttpRequest jarRequest = HttpRequest.newBuilder(downloadUri)
                    .timeout(Duration.ofSeconds(60))
                    .header("User-Agent", "AllianceCore-AutoUpdater")
                    .GET()
                    .build();

            HttpResponse<InputStream> jarResponse =
                    client.send(jarRequest, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream input = jarResponse.body()) {
                if (jarResponse.statusCode() != 200) {
                    plugin.getLogger().warning("Auto-update: JAR download returned HTTP "
                            + jarResponse.statusCode() + ".");
                    return;
                }

                long announcedSize = jarResponse.headers()
                        .firstValueAsLong("Content-Length").orElse(-1L);
                if (announcedSize > MAX_JAR_BYTES) {
                    plugin.getLogger().warning("Auto-update: downloaded JAR is larger than 32 MiB; rejected.");
                    return;
                }

                Path pluginsDirectory = plugin.getDataFolder().toPath().toAbsolutePath().getParent();
                if (pluginsDirectory == null) {
                    plugin.getLogger().warning("Auto-update: cannot locate the plugins directory.");
                    return;
                }
                Path updateDirectory = pluginsDirectory.resolve("update");
                Files.createDirectories(updateDirectory);
                temporaryFile = updateDirectory.resolve("AllianceCore.jar.download");
                Path targetFile = updateDirectory.resolve("AllianceCore.jar");

                long total = copyLimited(input, temporaryFile, MAX_JAR_BYTES);
                if (total < 1_024L) {
                    Files.deleteIfExists(temporaryFile);
                    temporaryFile = null;
                    plugin.getLogger().warning("Auto-update: downloaded file is unexpectedly small; rejected.");
                    return;
                }

                try {
                    Files.move(temporaryFile, targetFile,
                            StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporaryFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                }
                temporaryFile = null;
                plugin.getLogger().info("Auto-update: downloaded AllianceCore " + latestVersion
                        + " (" + total + " bytes). Paper will install it on the next server restart.");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            plugin.getLogger().warning("Auto-update was interrupted.");
        } catch (Exception ex) {
            plugin.getLogger().warning("Auto-update failed: " + ex.getClass().getSimpleName()
                    + ": " + ex.getMessage());
        } finally {
            if (temporaryFile != null) {
                try {
                    Files.deleteIfExists(temporaryFile);
                } catch (Exception ignored) {
                    // A leftover partial download is harmless; Paper only loads JAR files.
                }
            }
        }
    }

    private static long copyLimited(InputStream input, Path destination, long limit) throws java.io.IOException {
        long total = 0L;
        byte[] buffer = new byte[8_192];
        try (OutputStream output = Files.newOutputStream(destination)) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                total += read;
                if (total > limit) {
                    throw new java.io.IOException("download exceeds the 32 MiB safety limit");
                }
                output.write(buffer, 0, read);
            }
        }
        return total;
    }

    private static String findJarUrl(String assetsJson, String version) {
        int depth = 0;
        int objectStart = -1;
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < assetsJson.length(); i++) {
            char current = assetsJson.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '{') {
                if (depth == 0) objectStart = i;
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0 && objectStart >= 0) {
                    String asset = assetsJson.substring(objectStart, i + 1);
                    String name = jsonString(asset, "name");
                    String url = jsonString(asset, "browser_download_url");
                    if (name != null && url != null) {
                        String normalized = name.toLowerCase(Locale.ROOT);
                        if (normalized.equals(("alliancecore-" + version + ".jar").toLowerCase(Locale.ROOT))
                                || (normalized.startsWith("alliancecore-") && normalized.endsWith(".jar")
                                && normalized.contains(version.toLowerCase(Locale.ROOT)))) {
                            return url.replace("\\/", "/");
                        }
                    }
                    objectStart = -1;
                }
            }
        }
        return null;
    }

    private static String jsonArray(String json, String key) {
        Matcher matcher = Pattern.compile("\\\"" + Pattern.quote(key)
                + "\\\"\\\\s*:\\s*\\\\[").matcher(json);
        if (!matcher.find()) return null;

        // Walk the array while respecting quoted strings and escapes. A regex
        // ending at the first ']' breaks on values such as "github-actions[bot]".
        int start = matcher.end();
        int depth = 1;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < json.length(); i++) {
            char current = json.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (current == '\\\\') {
                    escaped = true;
                } else if (current == '"') {
                    inString = false;
                }
                continue;
            }
            if (current == '"') {
                inString = true;
            } else if (current == '[') {
                depth++;
            } else if (current == ']') {
                depth--;
                if (depth == 0) return json.substring(start, i);
            }
        }
        return null;
    }

    private static String jsonString(String json, String key) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(key)
                + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").matcher(json);
        if (!matcher.find()) return null;
        return matcher.group(1).replace("\\/", "/");
    }

    private static int compareVersions(String left, String right) {
        List<BigInteger> a = versionParts(left);
        List<BigInteger> b = versionParts(right);
        int size = Math.max(a.size(), b.size());
        for (int i = 0; i < size; i++) {
            BigInteger av = i < a.size() ? a.get(i) : BigInteger.ZERO;
            BigInteger bv = i < b.size() ? b.get(i) : BigInteger.ZERO;
            int comparison = av.compareTo(bv);
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    private static List<BigInteger> versionParts(String version) {
        List<BigInteger> parts = new ArrayList<>();
        Matcher matcher = Pattern.compile("\\d+").matcher(version == null ? "" : version);
        while (matcher.find()) parts.add(new BigInteger(matcher.group()));
        return parts;
    }
}
