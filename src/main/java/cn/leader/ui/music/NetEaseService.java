package cn.leader.ui.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.StringJoiner;

final class NetEaseService {
    record SearchPage(List<CloudMusic.Song> songs, boolean hasMore) {}
    record Details(CloudMusic.Song song, long albumId, String albumTitle, String coverUrl) {}
    record Source(String url, long durationMillis, long previewStartMillis, boolean preview) {}

    static SearchPage search(String query, int offset, int limit) throws IOException {
        if (offset < 0 || limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid search page");
        String term = query.strip();
        if (term.isEmpty()) return new SearchPage(List.of(), false);
        JsonObject response = request("search/get/web?type=1&offset=" + offset + "&limit=" + limit
                + "&s=" + URLEncoder.encode(term, StandardCharsets.UTF_8));
        if (!(response.get("result") instanceof JsonObject result)) throw new IOException("网易云搜索响应缺少结果");
        if (!(result.get("songs") instanceof JsonArray songs)) return new SearchPage(List.of(), false);
        var matches = new ArrayList<CloudMusic.Song>(songs.size());
        for (JsonElement element : songs) {
            if (element instanceof JsonObject entry) {
                CloudMusic.Song song = song(entry);
                if (song != null) matches.add(song);
            }
        }
        long total = number(result, "songCount", -1);
        boolean more = total >= 0 ? (long) offset + songs.size() < total : songs.size() == limit;
        return new SearchPage(List.copyOf(matches), !songs.isEmpty() && more);
    }

    static Details details(long id) throws IOException {
        JsonObject response = request("song/detail?ids=%5B" + id + "%5D");
        JsonObject entry = findId(response, "songs", id);
        CloudMusic.Song song = entry == null ? null : song(entry);
        if (song == null) throw new IOException("网易云没有这首歌曲的资料");
        JsonObject album = entry.get("album") instanceof JsonObject value ? value : null;
        String cover = string(album, "picUrl");
        return new Details(song, number(album, "id", 0), string(album, "name"),
                cover.isBlank() ? "" : mediaUri(cover).toString());
    }

    private static CloudMusic.Song song(JsonObject entry) {
        long id = number(entry, "id", 0);
        String name = string(entry, "name");
        if (id <= 0 || name.isBlank()) return null;
        var artist = new StringJoiner(" / ");
        if (entry.get("artists") instanceof JsonArray list) {
            for (JsonElement element : list) {
                if (element instanceof JsonObject item) {
                    String part = string(item, "name");
                    if (!part.isBlank()) artist.add(part);
                }
            }
        }
        long seconds = number(entry, "duration", 0) / 1000;
        return new CloudMusic.Song(id, name, artist.toString(), (int) Math.clamp(seconds, 0, Integer.MAX_VALUE));
    }

    static String lyrics(long id) throws IOException {
        JsonObject response = request("song/lyric?id=" + id + "&lv=1");
        return response.get("lrc") instanceof JsonObject lrc ? string(lrc, "lyric") : "";
    }

    static Source source(long id) throws IOException {
        JsonObject response = request("song/enhance/player/url/v1?level=standard&encodeType=mp3&ids=%5B" + id + "%5D");
        JsonObject stream = findId(response, "data", id);
        String url = string(stream, "url");
        if (url.isBlank() || number(stream, "code", 200) != 200)
            throw new IOException(CloudAccount.signedIn() ? "当前账号无法播放此曲" : "此曲需要登录或暂无音源");
        long duration = Math.max(0, number(stream, "time", 0));
        long start = 0;
        boolean preview = stream.get("freeTrialInfo") instanceof JsonObject;
        if (preview) {
            JsonObject trial = stream.getAsJsonObject("freeTrialInfo");
            long startSeconds = number(trial, "start", -1);
            long endSeconds = number(trial, "end", -1);
            if (startSeconds < 0 || endSeconds <= startSeconds || endSeconds > Integer.MAX_VALUE)
                throw new IOException("网易云未提供有效的试听区间");
            start = startSeconds * 1000;
            long length = (endSeconds - startSeconds) * 1000;
            duration = duration > 0 ? Math.min(duration, length) : length;
        }
        return new Source(mediaUri(url).toString(), duration, start, preview);
    }

    private static JsonObject findId(JsonObject response, String field, long id) {
        if (response.get(field) instanceof JsonArray array) {
            for (JsonElement value : array) {
                if (value instanceof JsonObject entry && number(entry, "id", 0) == id) return entry;
            }
        }
        return null;
    }

    private static JsonObject request(String path) throws IOException {
        checkInterrupted();
        try {
            JsonObject result = CloudAccount.json(path);
            checkInterrupted();
            if (number(result, "code", -1) != 200) throw new IOException("网易云请求失败");
            return result;
        } catch (JsonParseException | IllegalStateException invalid) {
            throw new IOException("网易云响应格式异常", invalid);
        }
    }

    private static String string(JsonObject object, String key) {
        return object != null && object.get(key) instanceof JsonPrimitive value && value.isString()
                ? value.getAsString() : "";
    }

    private static long number(JsonObject object, String key, long fallback) {
        if (object == null || !(object.get(key) instanceof JsonPrimitive value)) return fallback;
        try { return Long.parseLong(value.getAsString()); }
        catch (NumberFormatException invalid) { return fallback; }
    }

    private static URI mediaUri(String address) throws IOException {
        try {
            URI uri = URI.create(address);
            if (uri.getHost() == null || uri.getUserInfo() != null) throw new IOException("网易云媒体地址无效");
            if ("https".equalsIgnoreCase(uri.getScheme())) return uri;
            if ("http".equalsIgnoreCase(uri.getScheme())) return URI.create("https:" + uri.getRawSchemeSpecificPart());
        } catch (IllegalArgumentException invalid) {
            throw new IOException("网易云媒体地址无效", invalid);
        }
        throw new IOException("网易云媒体地址无效");
    }

    static InputStream openMedia(String url) throws IOException {
        checkInterrupted();
        var connection = (HttpURLConnection) mediaUri(url).toURL().openConnection();
        connection.setRequestProperty("Referer", "https://music.163.com/");
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(9000);
        try {
            return new BufferedInputStream(connection.getInputStream());
        } catch (IOException error) {
            connection.disconnect();
            throw error;
        }
    }

    static byte[] artwork(String coverUrl) throws IOException {
        if (coverUrl == null || coverUrl.isBlank()) return null;
        String url = coverUrl + (coverUrl.contains("?") ? "&" : "?") + "param=256y256";
        try (InputStream stream = openMedia(url)) {
            byte[] encoded = stream.readNBytes(1_048_577);
            if (encoded.length == 0 || encoded.length > 1_048_576) throw new IOException("网易云封面大小异常");
            return encoded;
        }
    }

    private static void checkInterrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("网易云请求已取消");
    }

    private NetEaseService() {}
}
