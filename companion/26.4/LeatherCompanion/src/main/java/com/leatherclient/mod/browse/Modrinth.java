package com.leatherclient.mod.browse;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Minimal Modrinth v2 client: search, newest compatible version, and hash lookups. Blocking - callers run it
// off the render thread (BrowseState's worker).
public final class Modrinth {
    private Modrinth() {}

    private static final String API = "https://api.modrinth.com/v2";
    private static final String UA = "dominic84p/leatherclient/companion (hi@leatherclient.net)";

    public static final String GAME_VERSION = FabricLoader.getInstance().getModContainer("minecraft")
            .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");

    public record Hit(String id, String slug, String title, String author, String description,
                      String iconUrl, long downloads) {}

    public record FileRef(String versionId, String versionName, String projectId, String url, String filename,
                          long size, String sha1, String sha512) {}

    public record Page(List<Hit> hits, int total) {}

    public static Page search(BrowseKind kind, String query, int offset, int limit) throws IOException {
        StringBuilder facets = new StringBuilder("[[\"project_type:").append(kind.projectType).append("\"]");
        if (!GAME_VERSION.isEmpty()) facets.append(",[\"versions:").append(GAME_VERSION).append("\"]");
        if (kind != BrowseKind.PACKS) facets.append(",").append(anyOf("categories", kind.loaders));
        facets.append("]");
        String url = API + "/search?limit=" + limit + "&offset=" + offset
                + "&index=" + (query.isBlank() ? "downloads" : "relevance")
                + "&query=" + enc(query.trim()) + "&facets=" + enc(facets.toString());
        JsonObject o = get(url).getAsJsonObject();
        List<Hit> hits = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("hits")) {
            JsonObject h = e.getAsJsonObject();
            hits.add(new Hit(str(h, "project_id"), str(h, "slug"), str(h, "title"), str(h, "author"),
                    str(h, "description"), str(h, "icon_url"), h.has("downloads") ? h.get("downloads").getAsLong() : 0));
        }
        return new Page(hits, o.has("total_hits") ? o.get("total_hits").getAsInt() : hits.size());
    }

    // Newest version of a project that runs on this game version and loader, or null if there is none.
    public static FileRef latest(BrowseKind kind, String projectId) throws IOException {
        StringBuilder url = new StringBuilder(API + "/project/").append(enc(projectId)).append("/version?loaders=")
                .append(enc(jsonList(kind.loaders)));
        if (!GAME_VERSION.isEmpty()) url.append("&game_versions=").append(enc(jsonList(new String[]{GAME_VERSION})));
        JsonArray versions = get(url.toString()).getAsJsonArray();
        if (versions.isEmpty()) return null;
        return fileOf(versions.get(0).getAsJsonObject());
    }

    // sha1 -> project id for every file Modrinth recognises; unknown files are simply absent.
    public static Map<String, String> projectsByHash(Collection<String> sha1s) throws IOException {
        Map<String, String> out = new HashMap<>();
        if (sha1s.isEmpty()) return out;
        JsonObject body = new JsonObject();
        JsonArray arr = new JsonArray();
        sha1s.forEach(arr::add);
        body.add("hashes", arr);
        body.addProperty("algorithm", "sha1");
        JsonObject res = post(API + "/version_files", body.toString()).getAsJsonObject();
        for (Map.Entry<String, JsonElement> e : res.entrySet()) {
            out.put(e.getKey(), str(e.getValue().getAsJsonObject(), "project_id"));
        }
        return out;
    }

    public static HttpURLConnection open(String url) throws IOException {
        URI uri = URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Blocked non-HTTPS URL");
        }
        String host = uri.getHost();
        if (host == null || !(host.equalsIgnoreCase("api.modrinth.com")
                || host.equalsIgnoreCase("cdn.modrinth.com")
                || host.equalsIgnoreCase("cdn-raw.modrinth.com"))) {
            throw new IOException("Blocked untrusted host: " + host);
        }
        HttpURLConnection c = (HttpURLConnection) uri.toURL().openConnection();
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("User-Agent", UA);
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        return c;
    }

    private static FileRef fileOf(JsonObject v) {
        JsonArray files = v.getAsJsonArray("files");
        JsonObject f = files.get(0).getAsJsonObject();
        for (JsonElement e : files) {
            if (e.getAsJsonObject().has("primary") && e.getAsJsonObject().get("primary").getAsBoolean()) { f = e.getAsJsonObject(); break; }
        }
        JsonObject hashes = f.getAsJsonObject("hashes");
        return new FileRef(str(v, "id"), str(v, "version_number"), str(v, "project_id"), str(f, "url"),
                str(f, "filename"), f.has("size") ? f.get("size").getAsLong() : -1, str(hashes, "sha1"), str(hashes, "sha512"));
    }

    private static JsonElement get(String url) throws IOException {
        HttpURLConnection c = open(url);
        return read(c);
    }

    private static JsonElement post(String url, String json) throws IOException {
        HttpURLConnection c = open(url);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = c.getOutputStream()) { out.write(json.getBytes(StandardCharsets.UTF_8)); }
        return read(c);
    }

    private static JsonElement read(HttpURLConnection c) throws IOException {
        int code = c.getResponseCode();
        if (code == 429) throw new IOException("Modrinth is rate limiting, try again in a minute");
        if (code / 100 != 2) throw new IOException("Modrinth returned HTTP " + code);
        try (InputStream in = c.getInputStream()) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } finally {
            c.disconnect();
        }
    }

    private static String anyOf(String facet, String[] values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) sb.append(i == 0 ? "" : ",").append('"').append(facet).append(':').append(values[i]).append('"');
        return sb.append("]").toString();
    }

    private static String jsonList(String[] values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.length; i++) sb.append(i == 0 ? "" : ",").append('"').append(values[i]).append('"');
        return sb.append("]").toString();
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static String enc(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8); }
}
