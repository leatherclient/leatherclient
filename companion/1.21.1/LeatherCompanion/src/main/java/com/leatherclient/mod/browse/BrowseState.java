package com.leatherclient.mod.browse;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// What's installed and what's downloading, kept per kind: each BrowseKind has its own folder scan and its own
// job table, so a mod, a resource pack and a shader with overlapping names or ids never share a state.
// All IO runs on two daemon threads (scans/API and downloads); the UI only reads the volatile snapshots.
public final class BrowseState {
    private BrowseState() {}

    public enum Status { QUEUED, DOWNLOADING, DONE, FAILED }

    public static final class Job {
        public final String title;
        public volatile Status status = Status.QUEUED;
        public volatile long done, total;
        public volatile String message = "Queued";
        Job(String title) { this.title = title; }
        public float progress() { return total > 0 ? Math.min(1f, done / (float) total) : 0f; }
        public boolean active() { return status == Status.QUEUED || status == Status.DOWNLOADING; }
    }

    private static final class Table {
        volatile Map<String, String> installed = Map.of(); // project id -> file name
        final Map<String, Job> jobs = new ConcurrentHashMap<>();
        volatile boolean scanning, scanned;
        volatile String error;
    }

    private static final Map<BrowseKind, Table> TABLES = new EnumMap<>(BrowseKind.class);
    static { for (BrowseKind k : BrowseKind.values()) TABLES.put(k, new Table()); }

    private static final ExecutorService WORKER = daemon("Leather-Browse");
    private static final ExecutorService DOWNLOADS = daemon("Leather-Browse-Download");
    private static final long MAX_BYTES = 512L * 1024 * 1024;
    // path -> "size:mtime:sha1", so a rescan only hashes files that changed
    private static final Map<Path, String> HASH_CACHE = new ConcurrentHashMap<>();

    public static Path folder(BrowseKind kind) {
        String sub = switch (kind) {
            case PACKS -> "resourcepacks";
            case SHADERS -> "shaderpacks";
        };
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().resolve(sub);
    }

    // Guarantees `p` is a direct, non-symlink child inside the real `resourcepacks/` or `shaderpacks/` directory.
    private static Path safeChild(Path dir, String filename) throws IOException {
        if (filename == null || filename.isEmpty() || filename.contains("/") || filename.contains("\\") || filename.contains("..")) {
            throw new IOException("Blocked unsafe filename");
        }
        if (Files.isSymbolicLink(dir)) throw new IOException("Blocked symlinked target directory");
        Path realDir = dir.toRealPath();
        Path child = realDir.resolve(filename).normalize();
        if (!realDir.equals(child.getParent())) throw new IOException("Blocked path outside target directory");
        if (Files.exists(child, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(child)) throw new IOException("Blocked symlinked file");
            if (!realDir.equals(child.toRealPath().getParent())) throw new IOException("Blocked escaped file path");
        }
        return child;
    }

    public static boolean installed(BrowseKind kind, String projectId) { return TABLES.get(kind).installed.containsKey(projectId); }
    public static String installedFile(BrowseKind kind, String projectId) { return TABLES.get(kind).installed.get(projectId); }
    public static int installedCount(BrowseKind kind) { return TABLES.get(kind).installed.size(); }
    public static Job job(BrowseKind kind, String projectId) { return TABLES.get(kind).jobs.get(projectId); }
    public static boolean scanning(BrowseKind kind) { return TABLES.get(kind).scanning; }
    public static String scanError(BrowseKind kind) { return TABLES.get(kind).error; }

    public static int activeJobs() {
        int n = 0;
        for (Table t : TABLES.values()) for (Job j : t.jobs.values()) if (j.active()) n++;
        return n;
    }

    public static void scanOnce(BrowseKind kind) {
        if (!TABLES.get(kind).scanned) rescan(kind);
    }

    public static void rescan(BrowseKind kind) {
        Table t = TABLES.get(kind);
        if (t.scanning) return;
        t.scanning = true;
        WORKER.execute(() -> {
            try {
                Map<String, String> byHash = new HashMap<>(); // sha1 -> file name
                Path dir = folder(kind);
                if (Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                    Path realDir = dir.toRealPath();
                    try (DirectoryStream<Path> files = Files.newDirectoryStream(realDir, "*" + kind.extension)) {
                        for (Path p : files) {
                            if (Files.isSymbolicLink(p) || !Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS) || p.getFileName().toString().startsWith(".")) continue;
                            if (!realDir.equals(p.toRealPath().getParent())) continue;
                            byHash.put(sha1Cached(p), p.getFileName().toString());
                        }
                    }
                }
                Map<String, String> installed = new HashMap<>();
                Modrinth.projectsByHash(byHash.keySet()).forEach((hash, project) -> installed.put(project, byHash.get(hash)));
                t.installed = Map.copyOf(installed);
                t.error = null;
            } catch (Exception e) {
                t.error = "Couldn't check installed " + kind.label.toLowerCase() + ": " + e.getMessage();
            } finally {
                t.scanned = true;
                t.scanning = false;
            }
        });
    }

    public static void install(BrowseKind kind, String projectId, String title) {
        Table t = TABLES.get(kind);
        Job existing = t.jobs.get(projectId);
        if ((existing != null && existing.active()) || t.installed.containsKey(projectId)) return;
        Job job = new Job(title);
        t.jobs.put(projectId, job);
        WORKER.execute(() -> {
            try {
                Modrinth.FileRef file = Modrinth.latest(kind, projectId);
                if (file == null) { fail(job, "No version for " + (Modrinth.GAME_VERSION.isEmpty() ? "this game version" : Modrinth.GAME_VERSION)); return; }
                DOWNLOADS.execute(() -> download(kind, projectId, file, job));
            } catch (Exception e) {
                fail(job, e.getMessage());
            }
        });
    }

    // Deletes the installed file. A loaded mod jar can be locked on Windows; then it's removed when the game exits.
    public static String remove(BrowseKind kind, String projectId) {
        Table t = TABLES.get(kind);
        String name = t.installed.get(projectId);
        if (name == null) return null;
        Path dir = folder(kind);
        Path p;
        try {
            p = safeChild(dir, name);
        } catch (IOException e) {
            return "Blocked unsafe path";
        }
        String result = "Removed";
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            p.toFile().deleteOnExit();
            result = "Removed after restart";
        }
        Map<String, String> next = new HashMap<>(t.installed);
        next.remove(projectId);
        t.installed = Map.copyOf(next);
        t.jobs.remove(projectId);
        HASH_CACHE.remove(p);
        return result;
    }

    public static void dismiss(BrowseKind kind, String projectId) {
        Job j = TABLES.get(kind).jobs.get(projectId);
        if (j != null && j.status == Status.FAILED) TABLES.get(kind).jobs.remove(projectId);
    }

    private static void download(BrowseKind kind, String projectId, Modrinth.FileRef file, Job job) {
        Path dir = folder(kind);
        Path part = null;
        try {
            if (Files.isSymbolicLink(dir)) throw new IOException("Blocked symlinked target directory");
            Files.createDirectories(dir);
            String name = safeName(file.filename(), kind);
            Path target = safeChild(dir, name);
            if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && file.sha1().equalsIgnoreCase(sha1Cached(target))) {
                finish(kind, projectId, name, job);
                return;
            }
            target = unique(dir, name);
            part = safeChild(dir, "." + target.getFileName() + ".part");
            job.status = Status.DOWNLOADING;
            job.message = "Downloading";
            job.total = file.size();
            HttpURLConnection c = Modrinth.open(file.url());
            if (c.getResponseCode() / 100 != 2) throw new IOException("HTTP " + c.getResponseCode());
            if (job.total <= 0) job.total = c.getContentLengthLong();
            MessageDigest sha512 = MessageDigest.getInstance("SHA-512");
            byte[] header = new byte[2];
            int headerRead = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = Files.newOutputStream(part)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (job.done + n > MAX_BYTES) throw new IOException("File is too large");
                    if (headerRead < 2) {
                        int take = Math.min(2 - headerRead, n);
                        System.arraycopy(buf, 0, header, headerRead, take);
                        headerRead += take;
                    }
                    out.write(buf, 0, n);
                    sha512.update(buf, 0, n);
                    job.done += n;
                }
            } finally {
                c.disconnect();
            }
            if (file.sha512().isEmpty() || !file.sha512().equalsIgnoreCase(HexFormat.of().formatHex(sha512.digest()))) {
                throw new IOException("Download failed hash verification");
            }
            if (".zip".equals(kind.extension) && (headerRead < 2 || header[0] != 'P' || header[1] != 'K')) {
                throw new IOException("Download is not a valid zip archive");
            }
            try {
                Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            }
            part = null;
            finish(kind, projectId, target.getFileName().toString(), job);
        } catch (Exception e) {
            fail(job, e.getMessage());
        } finally {
            if (part != null) try { Files.deleteIfExists(part); } catch (IOException ignored) {}
        }
    }

    private static void finish(BrowseKind kind, String projectId, String name, Job job) {
        Table t = TABLES.get(kind);
        Map<String, String> next = new HashMap<>(t.installed);
        next.put(projectId, name);
        t.installed = Map.copyOf(next);
        job.done = job.total;
        job.message = "Installed";
        job.status = Status.DONE;
    }

    private static void fail(Job job, String why) {
        job.message = why == null || why.isBlank() ? "Install failed" : why;
        job.status = Status.FAILED;
    }

    // Modrinth file names are user-supplied: keep only the last path segment, safe characters, and strictly .zip.
    private static String safeName(String raw, BrowseKind kind) {
        String n = raw == null ? "" : raw.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._+\\- ()\\[\\]]", "_");
        while (n.startsWith(".")) n = n.substring(1);
        if (n.toLowerCase().endsWith(".jar")) n = n.substring(0, n.length() - 4);
        if (n.isBlank()) n = "download";
        if (!n.toLowerCase().endsWith(".zip")) n += ".zip";
        return n;
    }

    private static Path unique(Path dir, String name) throws IOException {
        Path p = safeChild(dir, name);
        if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return p;
        int dot = name.lastIndexOf('.');
        String base = name.substring(0, dot), ext = name.substring(dot);
        for (int i = 2; ; i++) {
            p = safeChild(dir, base + " (" + i + ")" + ext);
            if (!Files.exists(p, LinkOption.NOFOLLOW_LINKS)) return p;
        }
    }

    private static String sha1Cached(Path p) throws Exception {
        String key = Files.size(p) + ":" + Files.getLastModifiedTime(p).toMillis() + ":";
        String cached = HASH_CACHE.get(p);
        if (cached != null && cached.startsWith(key)) return cached.substring(key.length());
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = Files.newInputStream(p)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
        }
        String hash = HexFormat.of().formatHex(md.digest());
        HASH_CACHE.put(p, key + hash);
        return hash;
    }

    private static ExecutorService daemon(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread th = new Thread(r, name);
            th.setDaemon(true);
            return th;
        });
    }
}
