package cn.leader.ui.music;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Collectors;

final class MusicLibrary {
    record Playlist(long id, String title, long creatorId, String creator, int trackCount, String coverUrl) {}

    static CompletableFuture<List<Playlist>> playlists() {
        return read(MusicLibrary::loadPlaylists);
    }

    static CompletableFuture<List<CloudMusic.Song>> tracks(long playlistId) {
        if (playlistId <= 0) return CompletableFuture.failedFuture(new IOException("歌单编号无效"));
        return read(revision -> loadTracks(playlistId, revision));
    }

    private static <T> CompletableFuture<T> read(AccountRead<T> read) {
        return CloudAccount.prepare().thenApply(ignored -> CloudAccount.revision()).thenApplyAsync(revision -> {
            try {
                CloudAccount.checkSession(revision);
                T result = read.load(revision);
                CloudAccount.checkSession(revision);
                return result;
            } catch (IOException failure) {
                throw new CompletionException(failure);
            }
        }, task -> Thread.ofVirtual().name("Leader music library").start(task));
    }

    private static List<Playlist> loadPlaylists(int revision) throws IOException {
        long uid = CloudAccount.userId(revision);
        var playlists = new LinkedHashMap<Long, Playlist>();
        int offset = 0;
        while (true) {
            JsonObject response = request("user/playlist?uid=" + uid + "&limit=100&offset=" + offset, revision);
            if (!(response.get("playlist") instanceof JsonArray page)) throw new IOException("无法读取歌单列表");
            int before = playlists.size();
            for (JsonElement row : page) {
                if (!(row instanceof JsonObject item)) continue;
                long id = number(item, "id");
                if (id <= 0) continue;
                JsonObject creator = item.get("creator") instanceof JsonObject user ? user : null;
                long owner = number(item, "userId");
                if (owner <= 0) owner = number(creator, "userId");
                var playlist = new Playlist(id, text(item, "name"), owner, text(creator, "nickname"),
                        (int) number(item, "trackCount"), text(item, "coverImgUrl"));
                playlists.putIfAbsent(id, playlist);
            }
            boolean more = response.get("more") instanceof JsonPrimitive flag && flag.getAsBoolean();
            if (!more || page.isEmpty() || before == playlists.size()) break;
            offset += page.size();
        }
        return List.copyOf(playlists.values());
    }

    private static List<CloudMusic.Song> loadTracks(long id, int revision) throws IOException {
        JsonObject details = request("v6/playlist/detail?id=" + id + "&n=1000&s=0", revision);
        if (!(details.get("playlist") instanceof JsonObject playlist)) throw new IOException("无法读取这张歌单");
        var songs = new LinkedHashMap<Long, CloudMusic.Song>();
        collectSongs(playlist.get("tracks"), songs);
        if (!(playlist.get("trackIds") instanceof JsonArray trackIds)) return List.copyOf(songs.values());
        if (trackIds.isEmpty()) return List.copyOf(songs.values());

        var order = new ArrayList<Long>(trackIds.size());
        var missing = new LinkedHashSet<Long>();
        for (JsonElement item : trackIds) {
            if (!(item instanceof JsonObject row)) continue;
            long trackId = number(row, "id");
            if (trackId <= 0) continue;
            order.add(trackId);
            if (!songs.containsKey(trackId)) missing.add(trackId);
        }
        List<Long> missingIds = List.copyOf(missing);
        for (int first = 0; first < missingIds.size(); first += 100) {
            List<Long> batch = missingIds.subList(first, Math.min(missingIds.size(), first + 100));
            String ids = batch.stream().map(String::valueOf).collect(Collectors.joining(","));
            var result = request("song/detail?ids=%5B" + ids + "%5D", revision);
            if (!(result.get("songs") instanceof JsonArray tracks)) throw new IOException("无法获取曲目信息");
            collectSongs(tracks, songs);
        }
        var orderedSongs = new ArrayList<CloudMusic.Song>(order.size());
        for (long trackId : order) {
            CloudMusic.Song song = songs.get(trackId);
            if (song != null) orderedSongs.add(song);
        }
        return List.copyOf(orderedSongs);
    }

    private static void collectSongs(JsonElement rows, Map<Long, CloudMusic.Song> songs) {
        if (!(rows instanceof JsonArray list)) return;
        for (JsonElement row : list) {
            if (!(row instanceof JsonObject song)) continue;
            long id = number(song, "id");
            String title = text(song, "name");
            if (id <= 0 || title.isBlank()) continue;
            var names = new ArrayList<String>();
            JsonElement artists = song.has("ar") ? song.get("ar") : song.get("artists");
            if (artists instanceof JsonArray array) {
                for (JsonElement element : array) {
                    if (element instanceof JsonObject artist) {
                        String name = text(artist, "name");
                        if (!name.isBlank()) names.add(name);
                    }
                }
            }
            long millis = number(song, song.has("dt") ? "dt" : "duration");
            songs.put(id, new CloudMusic.Song(id, title, String.join(" / ", names), (int) (millis / 1000)));
        }
    }

    private static JsonObject request(String path, int revision) throws IOException {
        JsonObject response = CloudAccount.json(path, revision);
        if (number(response, "code") != 200) throw new IOException("网易云暂时无法读取歌单");
        return response;
    }

    private static String text(JsonObject object, String key) {
        return object != null && object.get(key) instanceof JsonPrimitive value ? value.getAsString() : "";
    }

    private static long number(JsonObject object, String key) {
        if (object == null || !(object.get(key) instanceof JsonPrimitive value)) return 0;
        try { return value.getAsLong(); } catch (NumberFormatException ignored) { return 0; }
    }

    @FunctionalInterface
    private interface AccountRead<T> { T load(int revision) throws IOException; }

    private MusicLibrary() {}
}
