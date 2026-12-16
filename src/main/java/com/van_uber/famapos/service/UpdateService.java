package com.van_uber.famapos.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.van_uber.famapos.FamaposApplication;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class UpdateService {

    private static final Logger log = LoggerFactory.getLogger(UpdateService.class);
    private static final String GITHUB_API_TEMPLATE = "https://api.github.com/repos/%s/%s/releases/latest";
    private static final String USER_AGENT = "FaMa-POS-Updater";
    private static final Pattern SHA256_HEX_PATTERN = Pattern.compile("([a-fA-F0-9]{64})");

    public record UpdateInfo(
            String currentVersion,
            String latestVersion,
            String releaseTitle,
            String releaseNotes,
            String downloadUrl,
            String sha256Url,
            long assetSizeBytes,
            String releasePageUrl
    ) {}

    @FunctionalInterface
    public interface ProgressListener {
        /**
         * @param statusMessage mensaje legible para mostrar en la UI
         * @param progress valor entre 0.0 y 1.0, o -1.0 para progreso indeterminado
         */
        void onProgress(String statusMessage, double progress);
    }

    private final ObjectMapper objectMapper;
    private final BuildProperties buildProperties;
    private final boolean enabled;
    private final String repoOwner;
    private final String repoName;
    private final String assetName;
    private final String installDir;
    private final String runScript;
    private final String backupScript;
    private final int connectTimeoutSeconds;
    private final int requestTimeoutSeconds;
    private final HttpClient httpClient;
    private final AtomicBoolean startupCheckTriggered = new AtomicBoolean(false);

    public UpdateService(
            ObjectProvider<BuildProperties> buildPropertiesProvider,
            @Value("${app.updater.enabled:true}") boolean enabled,
            @Value("${app.updater.repo-owner:IhebelTenorio}") String repoOwner,
            @Value("${app.updater.repo-name:fama-pos}") String repoName,
            @Value("${app.updater.asset-name:famapos.jar}") String assetName,
            @Value("${app.updater.install-dir:/opt/famapos}") String installDir,
            @Value("${app.updater.run-script:/opt/famapos/run.sh}") String runScript,
            @Value("${app.updater.backup-script:/opt/famapos/backup.sh}") String backupScript,
            @Value("${app.updater.connect-timeout-seconds:5}") int connectTimeoutSeconds,
            @Value("${app.updater.request-timeout-seconds:10}") int requestTimeoutSeconds
    ) {
        this.objectMapper = new ObjectMapper();
        this.buildProperties = buildPropertiesProvider.getIfAvailable();
        this.enabled = enabled;
        this.repoOwner = repoOwner;
        this.repoName = repoName;
        this.assetName = assetName;
        this.installDir = installDir;
        this.runScript = runScript;
        this.backupScript = backupScript;
        this.connectTimeoutSeconds = connectTimeoutSeconds;
        this.requestTimeoutSeconds = requestTimeoutSeconds;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(1, connectTimeoutSeconds)))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Garantiza que la comprobación automática al inicio corra solo una vez por ejecución,
     * evitando mostrar nuevamente la ventana si el operador cierra sesión y regresa al Login.
     */
    public boolean claimStartupCheck() {
        return enabled && startupCheckTriggered.compareAndSet(false, true);
    }

    public String getCurrentVersion() {
        if (buildProperties != null && buildProperties.getVersion() != null && !buildProperties.getVersion().isBlank()) {
            return buildProperties.getVersion().trim();
        }
        Package pkg = FamaposApplication.class.getPackage();
        if (pkg != null && pkg.getImplementationVersion() != null && !pkg.getImplementationVersion().isBlank()) {
            return pkg.getImplementationVersion().trim();
        }
        return "0.0.1-SNAPSHOT";
    }

    /**
     * Consulta GitHub Releases en busca de una versión más reciente.
     * Nunca lanza excepciones hacia la UI: si no hay internet o no hay releases, retorna Optional.empty().
     */
    public Optional<UpdateInfo> checkForUpdate() {
        if (!enabled) {
            return Optional.empty();
        }

        String url = String.format(GITHUB_API_TEMPLATE, repoOwner, repoName);
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(Math.max(2, requestTimeoutSeconds)))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() == 404) {
                log.info("No se encontraron releases publicados aún en {}/{}.", repoOwner, repoName);
                return Optional.empty();
            }
            if (response.statusCode() != 200) {
                log.warn("GitHub Releases respondió HTTP {} al verificar actualizaciones.", response.statusCode());
                return Optional.empty();
            }
            return parseReleaseJson(response.body(), getCurrentVersion(), assetName);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.info("Verificación de actualizaciones interrumpida.");
            return Optional.empty();
        } catch (Exception e) {
            log.info("No se pudo verificar actualizaciones (posiblemente sin conexión a internet): {}", e.getMessage());
            return Optional.empty();
        }
    }

    public Optional<UpdateInfo> parseReleaseJson(String jsonBody, String currentVersion, String preferredAssetName) {
        try {
            JsonNode root = objectMapper.readTree(jsonBody);
            if (root.path("draft").asBoolean(false) || root.path("prerelease").asBoolean(false)) {
                return Optional.empty();
            }

            String tagName = root.path("tag_name").asText("").trim();
            if (tagName.isBlank()) {
                return Optional.empty();
            }

            String normalizedRemote = stripLeadingV(tagName);
            if (!isNewerVersion(normalizedRemote, currentVersion)) {
                log.info("FaMa POS está actualizado (actual: {}, último release: {}).", currentVersion, tagName);
                return Optional.empty();
            }

            JsonNode assets = root.path("assets");
            if (!assets.isArray() || assets.isEmpty()) {
                log.warn("El release {} no tiene archivos adjuntos (.jar).", tagName);
                return Optional.empty();
            }

            JsonNode jarAsset = null;
            JsonNode sha256Asset = null;

            for (JsonNode asset : assets) {
                String name = asset.path("name").asText("");
                String lower = name.toLowerCase(Locale.ROOT);
                if (name.equalsIgnoreCase(preferredAssetName)) {
                    jarAsset = asset;
                } else if (jarAsset == null && lower.endsWith(".jar")
                        && !lower.endsWith("-sources.jar")
                        && !lower.endsWith("-javadoc.jar")) {
                    jarAsset = asset;
                }
            }

            if (jarAsset == null) {
                log.warn("El release {} no contiene ningún archivo .jar instalable.", tagName);
                return Optional.empty();
            }

            String chosenJarName = jarAsset.path("name").asText("");
            for (JsonNode asset : assets) {
                String name = asset.path("name").asText("");
                String lower = name.toLowerCase(Locale.ROOT);
                if (name.equalsIgnoreCase(chosenJarName + ".sha256")) {
                    sha256Asset = asset;
                    break;
                } else if (sha256Asset == null && lower.endsWith(".sha256")) {
                    sha256Asset = asset;
                }
            }

            String downloadUrl = jarAsset.path("browser_download_url").asText("").trim();
            if (downloadUrl.isBlank()) {
                return Optional.empty();
            }

            long assetSize = jarAsset.path("size").asLong(-1L);
            String sha256Url = sha256Asset != null ? sha256Asset.path("browser_download_url").asText("").trim() : null;
            if (sha256Url != null && sha256Url.isBlank()) {
                sha256Url = null;
            }

            String releaseTitle = root.path("name").asText("").trim();
            if (releaseTitle.isBlank()) {
                releaseTitle = "FaMa POS " + tagName;
            }

            String releaseNotes = root.path("body").asText("").trim();
            if (releaseNotes.isBlank()) {
                releaseNotes = "Mejoras generales y correcciones de errores.";
            }

            String htmlUrl = root.path("html_url").asText("").trim();

            return Optional.of(new UpdateInfo(
                    stripLeadingV(currentVersion),
                    normalizedRemote,
                    releaseTitle,
                    releaseNotes,
                    downloadUrl,
                    sha256Url,
                    assetSize,
                    htmlUrl
            ));
        } catch (Exception e) {
            log.warn("Error al interpretar la respuesta de GitHub Releases: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Descarga el nuevo .jar, valida su integridad (cabecera ZIP + SHA-256 si está disponible),
     * respalda el .jar anterior, reemplaza el archivo y programa el reinicio automático sin terminal.
     */
    public void downloadAndInstall(UpdateInfo info, ProgressListener listener) throws IOException, InterruptedException {
        ProgressListener reporter = listener != null ? listener : (msg, p) -> {};

        Path targetJar = resolveTargetJarPath();
        Path parentDir = targetJar.getParent();
        if (parentDir == null || !Files.isWritable(parentDir)) {
            throw new IOException("No se tienen permisos de escritura en la carpeta de instalación: " + parentDir);
        }

        // 1. Respaldo preventivo de la base de datos (best-effort)
        runDatabaseBackupBestEffort(reporter);

        // 2. Descarga del archivo .jar en un archivo temporal
        Path tempJar = targetJar.resolveSibling(targetJar.getFileName() + ".download");
        Path backupJar = targetJar.resolveSibling(targetJar.getFileName() + ".bak");

        try {
            reporter.onProgress("Conectando con GitHub para descargar v" + info.latestVersion() + "...", -1.0);
            String downloadedSha256 = downloadFileWithProgress(info.downloadUrl(), tempJar, info.assetSizeBytes(), reporter);

            // 3. Validaciones de integridad
            reporter.onProgress("Verificando integridad del archivo descargado...", -1.0);
            verifyJarFile(tempJar, info.assetSizeBytes());

            if (info.sha256Url() != null && !info.sha256Url().isBlank()) {
                String expectedSha256 = fetchExpectedSha256(info.sha256Url());
                if (expectedSha256 != null && !expectedSha256.equalsIgnoreCase(downloadedSha256)) {
                    throw new IOException("La verificación SHA-256 no coincide. La descarga pudo haberse corrompido.");
                }
            }

            // 4. Respaldo del JAR actual y reemplazo atómico
            reporter.onProgress("Instalando nueva versión...", -1.0);
            if (Files.exists(targetJar)) {
                Files.copy(targetJar, backupJar, StandardCopyOption.REPLACE_EXISTING);
            }

            try {
                Files.move(tempJar, targetJar, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempJar, targetJar, StandardCopyOption.REPLACE_EXISTING);
            }

            // 5. Programar reinicio automático en segundo plano sin abrir terminal
            reporter.onProgress("Actualización lista. Reiniciando FaMa POS...", 1.0);
            scheduleDetachedRestart(targetJar);
        } catch (IOException | InterruptedException | RuntimeException e) {
            Files.deleteIfExists(tempJar);
            throw e;
        }
    }

    private void runDatabaseBackupBestEffort(ProgressListener reporter) {
        Path scriptPath = Path.of(backupScript);
        if (!Files.isRegularFile(scriptPath) || !Files.isExecutable(scriptPath)) {
            return;
        }
        reporter.onProgress("Respaldando base de datos antes de actualizar...", -1.0);
        try {
            Process process = new ProcessBuilder("/bin/bash", scriptPath.toString())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            boolean finished = process.waitFor(45, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                log.warn("El respaldo previo a la actualización excedió el tiempo límite y se omitió.");
            } else if (process.exitValue() != 0) {
                log.warn("El script de respaldo devolvió código {}. Se continuará con la actualización.", process.exitValue());
            } else {
                log.info("Respaldo preventivo de base de datos completado antes de actualizar.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("No se pudo ejecutar el respaldo preventivo: {}", e.getMessage());
        }
    }

    private String downloadFileWithProgress(String downloadUrl, Path destination, long knownSizeBytes, ProgressListener reporter)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(downloadUrl))
                .timeout(Duration.ofMinutes(10))
                .header("User-Agent", USER_AGENT)
                .GET()
                .build();

        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            throw new IOException("No se pudo descargar la actualización (HTTP " + response.statusCode() + ").");
        }

        long contentLength = response.headers().firstValueAsLong("Content-Length").orElse(knownSizeBytes);
        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 no disponible en la JVM", e);
        }

        byte[] buffer = new byte[16 * 1024];
        long totalRead = 0L;
        long lastReportedBytes = 0L;

        try (InputStream body = response.body();
             DigestInputStream digestStream = new DigestInputStream(body, sha256);
             OutputStream out = Files.newOutputStream(destination)) {

            int bytesRead;
            while ((bytesRead = digestStream.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedException("Descarga cancelada.");
                }
                out.write(buffer, 0, bytesRead);
                totalRead += bytesRead;

                if (totalRead - lastReportedBytes >= 131_072 || (contentLength > 0 && totalRead >= contentLength)) {
                    lastReportedBytes = totalRead;
                    if (contentLength > 0) {
                        double ratio = Math.min(1.0, (double) totalRead / contentLength);
                        int pct = (int) Math.round(ratio * 100);
                        String msg = String.format(Locale.US, "Descargando actualización... %d%% (%.1f / %.1f MB)",
                                pct, totalRead / 1_048_576.0, contentLength / 1_048_576.0);
                        reporter.onProgress(msg, ratio);
                    } else {
                        String msg = String.format(Locale.US, "Descargando actualización... %.1f MB",
                                totalRead / 1_048_576.0);
                        reporter.onProgress(msg, -1.0);
                    }
                }
            }
        }

        return HexFormat.of().formatHex(sha256.digest());
    }

    private String fetchExpectedSha256(String sha256Url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(sha256Url))
                    .timeout(Duration.ofSeconds(Math.max(5, requestTimeoutSeconds)))
                    .header("User-Agent", USER_AGENT)
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.warn("No se pudo descargar el archivo .sha256 (HTTP {}).", response.statusCode());
                return null;
            }
            return extractSha256Hex(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            log.warn("Error al consultar archivo .sha256: {}", e.getMessage());
            return null;
        }
    }

    public static String extractSha256Hex(String sha256Content) {
        if (sha256Content == null || sha256Content.isBlank()) {
            return null;
        }
        Matcher matcher = SHA256_HEX_PATTERN.matcher(sha256Content.trim());
        return matcher.find() ? matcher.group(1).toLowerCase(Locale.ROOT) : null;
    }

    public static void verifyJarFile(Path jarFile, long expectedSizeBytes) throws IOException {
        if (!Files.isRegularFile(jarFile)) {
            throw new IOException("El archivo descargado no existe.");
        }
        long actualSize = Files.size(jarFile);
        if (actualSize < 1024) {
            throw new IOException("El archivo descargado está incompleto o vacío.");
        }
        if (expectedSizeBytes > 0 && actualSize != expectedSizeBytes) {
            throw new IOException("El tamaño descargado (" + actualSize + " bytes) no coincide con el esperado (" + expectedSizeBytes + " bytes).");
        }
        byte[] magic = new byte[4];
        try (InputStream in = Files.newInputStream(jarFile)) {
            if (in.read(magic) < 4 || magic[0] != 0x50 || magic[1] != 0x4B || magic[2] != 0x03 || magic[3] != 0x04) {
                throw new IOException("El archivo descargado no es un archivo JAR válido.");
            }
        }
    }

    public Path resolveTargetJarPath() throws IOException {
        Optional<Path> runningJar = detectRunningJarPath();
        if (runningJar.isPresent()) {
            return runningJar.get();
        }

        Path installedJar = Path.of(installDir, assetName);
        if (Files.isRegularFile(installedJar)) {
            return installedJar;
        }

        throw new IOException("No se detectó una instalación empaquetada (.jar) en " + installDir
                + ". En modo desarrollo ejecuta la compilación desde Maven o instala con deploy/install.sh.");
    }

    Optional<Path> detectRunningJarPath() {
        try {
            URL location = FamaposApplication.class.getProtectionDomain().getCodeSource().getLocation();
            return extractJarPathFromCodeSourceUrl(location != null ? location.toString() : null);
        } catch (Exception e) {
            log.debug("No se pudo inspeccionar la ruta del JAR actual: {}", e.getMessage());
            return Optional.empty();
        }
    }

    static Optional<Path> extractJarPathFromCodeSourceUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return Optional.empty();
        }
        String candidate = null;
        if (rawUrl.startsWith("jar:nested:")) {
            String withoutPrefix = rawUrl.substring("jar:nested:".length());
            int bangIndex = withoutPrefix.indexOf("/!");
            if (bangIndex < 0) {
                bangIndex = withoutPrefix.indexOf('!');
            }
            if (bangIndex > 0) {
                candidate = withoutPrefix.substring(0, bangIndex);
            }
        } else if (rawUrl.startsWith("jar:file:")) {
            String withoutPrefix = rawUrl.substring("jar:file:".length());
            int bangIndex = withoutPrefix.indexOf('!');
            if (bangIndex > 0) {
                candidate = withoutPrefix.substring(0, bangIndex);
            }
        } else if (rawUrl.startsWith("file:") && rawUrl.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            candidate = rawUrl.substring("file:".length());
        }

        if (candidate == null || !candidate.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            return Optional.empty();
        }

        String decoded = URLDecoder.decode(candidate, StandardCharsets.UTF_8);
        Path path = Path.of(decoded);
        return Files.isRegularFile(path) ? Optional.of(path) : Optional.empty();
    }

    private void scheduleDetachedRestart(Path targetJar) throws IOException {
        Path runScriptPath = Path.of(runScript);
        Path installPath = Path.of(installDir).toAbsolutePath().normalize();
        Path normalizedTarget = targetJar.toAbsolutePath().normalize();

        ProcessBuilder pb;
        if (Files.isRegularFile(runScriptPath)
                && Files.isExecutable(runScriptPath)
                && normalizedTarget.startsWith(installPath)) {
            pb = new ProcessBuilder(
                    "/bin/bash",
                    "-c",
                    "nohup /bin/bash -c 'sleep 1.5; exec \"$1\"' _ \"$1\" >/dev/null 2>&1 &",
                    "_",
                    runScriptPath.toString()
            );
        } else {
            String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            pb = new ProcessBuilder(
                    "/bin/bash",
                    "-c",
                    "nohup /bin/bash -c 'sleep 1.5; exec \"$1\" -Xms256m -Xmx768m -jar \"$2\"' _ \"$1\" \"$2\" >/dev/null 2>&1 &",
                    "_",
                    javaBin,
                    normalizedTarget.toString()
            );
        }

        pb.redirectInput(ProcessBuilder.Redirect.from(Path.of("/dev/null").toFile()));
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        pb.start();
    }

    public static String stripLeadingV(String version) {
        if (version == null) {
            return "";
        }
        String trimmed = version.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            return trimmed.substring(1).trim();
        }
        return trimmed;
    }

    public static boolean isNewerVersion(String remoteVersion, String currentVersion) {
        return compareVersions(remoteVersion, currentVersion) > 0;
    }

    /**
     * Compara dos versiones estilo SemVer (ej. "1.2.0", "v1.2.1", "0.0.1-SNAPSHOT").
     * Una versión estable siempre es mayor que su pre-release equivalente (1.0.0 > 1.0.0-SNAPSHOT).
     */
    public static int compareVersions(String v1, String v2) {
        String clean1 = stripLeadingV(v1);
        String clean2 = stripLeadingV(v2);

        String[] parts1 = clean1.split("-", 2);
        String[] parts2 = clean2.split("-", 2);

        String[] nums1 = parts1[0].split("\\.");
        String[] nums2 = parts2[0].split("\\.");
        int maxLen = Math.max(nums1.length, nums2.length);

        for (int i = 0; i < maxLen; i++) {
            int n1 = i < nums1.length ? parseVersionSegment(nums1[i]) : 0;
            int n2 = i < nums2.length ? parseVersionSegment(nums2[i]) : 0;
            if (n1 != n2) {
                return Integer.compare(n1, n2);
            }
        }

        boolean pre1 = parts1.length > 1 && !parts1[1].isBlank();
        boolean pre2 = parts2.length > 1 && !parts2[1].isBlank();
        if (!pre1 && pre2) {
            return 1;
        }
        if (pre1 && !pre2) {
            return -1;
        }
        if (pre1) {
            return parts1[1].compareToIgnoreCase(parts2[1]);
        }
        return 0;
    }

    private static int parseVersionSegment(String segment) {
        if (segment == null || segment.isBlank()) {
            return 0;
        }
        String digits = segment.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
