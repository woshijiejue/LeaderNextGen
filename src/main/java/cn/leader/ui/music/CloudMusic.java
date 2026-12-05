package cn.leader.ui.music;

import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;

public final class CloudMusic {
    public record Song(long id, String title, String artist, int duration) {}
    private record Line(long millis, String text) {}
    private static final Pattern STAMP = Pattern.compile("\\[(\\d{1,8}):([0-5]\\d)(?:[.:](\\d{1,3}))?]");
    private static final Pattern OFFSET = Pattern.compile("(?im)^\\h*\\[offset:\\h*([+-]?\\d{1,10})\\h*]\\h*$");
    private static volatile Playback active;
    private static final PlaybackQueue queue = new PlaybackQueue();
    private static volatile int volume = 100;

    public static synchronized void playFrom(List<Song> songs, int index) {
        queue.replace(songs, index);
        start(queue.current(), -1, false);
    }

    public static synchronized void playQueued(int index) {
        queue.select(index);
        start(queue.current(), -1, false);
    }

    public static synchronized void skip(int offset) {
        if (queue.songs().isEmpty()) return;
        queue.advance(offset, false);
        start(queue.current(), -1, false);
    }

    public static synchronized List<Song> queueSongs() { return queue.songs(); }
    public static synchronized int queueIndex() { return queue.index(); }
    public static synchronized boolean hasQueue() { return queue.songs().size() > 1; }
    public static synchronized void cycleOrder() { queue.cycleOrder(); }
    public static synchronized void setOrder(String label) { queue.setOrder(label); }
    public static synchronized String orderLabel() { return queue.orderLabel(); }
    public static int volume() { return volume; }
    public static void setVolume(int percent) { volume = Math.clamp(percent, 0, 100); }
    public static long songId() { Playback current = active; return current == null ? 0 : current.song.id(); }

    public static List<Song> search(String query) throws IOException {
        return NetEaseService.search(query, 0, 8).songs();
    }

    public static void play(Song song) {
        playFrom(List.of(song), 0);
    }

    private static void start(Song song, long seekMillis, boolean paused) {
        Playback previous = active;
        boolean sameSong = previous != null && previous.song.id() == song.id();
        Metadata metadata = sameSong ? previous.metadata : new Metadata(song.id());
        Playback next = new Playback(song, metadata, seekMillis, paused);
        if (sameSong && seekMillis >= 0) next.durationMillis = previous.durationMillis;
        active = next;
        if (previous != null) {
            previous.cancel();
            if (!sameSong) previous.metadata.worker.interrupt();
        }
        if (!sameSong) metadata.worker.start();
        next.worker.start();
    }

    public static synchronized void stop() {
        queue.clear();
        Playback previous = active;
        active = null;
        if (previous != null) {
            previous.cancel();
            previous.metadata.worker.interrupt();
        }
    }

    public static synchronized void togglePause() {
        Playback current = active;
        if (current == null) return;
        if (current.finished) start(current.song, -1, false);
        else current.toggle();
    }

    public static boolean canSeek() {
        Playback current = active;
        return current != null && current.durationMillis > 0 && (current.started || current.seeking) && !current.finished;
    }

    public static synchronized void seek(double fraction) {
        if (!canSeek() || !Double.isFinite(fraction)) return;
        Playback current = active;
        long target = Math.min(current.durationMillis - 1,
                Math.round(current.durationMillis * Math.clamp(fraction, 0D, 1D)));
        start(current.song, target, current.paused);
    }

    public static String status() {
        Playback current = active;
        if (current == null) return "尚未播放";
        return current.paused && !current.finished ? "已暂停" : current.status;
    }

    public static boolean playing() {
        Playback current = active;
        return current != null && current.started && !current.paused && !current.finished;
    }

    public static String title() { Playback current = active; return current == null ? "" : current.song.title(); }
    public static String artist() { Playback current = active; return current == null ? "" : current.song.artist(); }
    public static String coverUrl() { Playback current = active; return current == null ? "" : current.metadata.cover; }
    public static byte[] coverBytes() { Playback current = active; return current == null ? null : current.metadata.coverBytes; }
    public static long positionMillis() { Playback current = active; return current == null ? 0L : current.millis; }
    public static int positionSeconds() { return (int) (positionMillis() / 1000); }
    public static float playbackProgress() {
        Playback current = active;
        if (current == null) return 0F;
        long duration = current.durationMillis;
        return duration > 0 ? Math.clamp(current.millis / (float) duration, 0F, 1F) : 0F;
    }
    public static int durationSeconds() { Playback current = active; return current == null ? 0 : (int) Math.ceilDiv(current.durationMillis, 1000L); }

    public static String lyric(int offset) {
        Playback current = active;
        if (current == null || !current.started || current.finished) return "";
        List<Line> lines = current.metadata.lyrics;
        int index = lineIndex(lines, current.millis + current.lyricOffsetMillis) + offset;
        return lineText(lines, index);
    }

    public record LyricFrame(String previous, String current, String next, float transition) {}
    private static final LyricFrame NO_LYRICS = new LyricFrame("", "", "", 1);

    public static LyricFrame lyricFrame() {
        Playback playback = active;
        if (playback == null || !playback.started || playback.finished || playback.metadata.lyrics.isEmpty()) return NO_LYRICS;
        List<Line> lines = playback.metadata.lyrics;
        long position = playback.millis + playback.lyricOffsetMillis;
        int index = lineIndex(lines, position);
        float progress = index < 0 ? 1F : Math.min(1F, (position - lines.get(index).millis) / 220F);
        return new LyricFrame(lineText(lines, index - 1), lineText(lines, index), lineText(lines, index + 1),
                progress * progress * (3F - 2F * progress));
    }

    private static int lineIndex(List<Line> lines, long position) {
        int low = 0;
        int high = lines.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (lines.get(middle).millis() <= position) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }

    private static String lineText(List<Line> lines, int index) {
        return index >= 0 && index < lines.size() ? lines.get(index).text() : "";
    }

    private static List<Line> parseLyrics(String lyrics) {
        var offsetTag = OFFSET.matcher(lyrics);
        long offset = 0;
        while (offsetTag.find()) offset = Long.parseLong(offsetTag.group(1));
        var lines = new TreeMap<Long, String>();
        for (String row : lyrics.lines().toList()) {
            var matcher = STAMP.matcher(row);
            String text = matcher.replaceAll("").strip();
            matcher.reset();
            while (matcher.find()) {
                String fraction = matcher.group(3);
                long millis = (Long.parseLong(matcher.group(1)) * 60 + Long.parseLong(matcher.group(2))) * 1000;
                if (fraction != null) millis += Integer.parseInt((fraction + "00").substring(0, 3));
                lines.merge(millis - offset, text, (first, second) -> first.isEmpty() ? second : first);
            }
        }
        return lines.entrySet().stream().map(entry -> new Line(entry.getKey(), entry.getValue())).toList();
    }

    private static final class Metadata {
        final Thread worker;
        volatile String cover = "";
        volatile byte[] coverBytes;
        volatile List<Line> lyrics = List.of();

        Metadata(long songId) {
            worker = Thread.ofVirtual().name("Leader song details").unstarted(() -> load(songId));
        }

        private void load(long songId) {
            try {
                lyrics = parseLyrics(NetEaseService.lyrics(songId));
            } catch (IOException ignored) {}
            if (Thread.currentThread().isInterrupted()) return;
            try {
                cover = NetEaseService.details(songId).coverUrl();
                if (!Thread.currentThread().isInterrupted()) coverBytes = NetEaseService.artwork(cover);
            } catch (IOException ignored) {}
        }
    }

    private static final class Playback {
        final Song song;
        final Metadata metadata;
        final Thread worker;
        final long seekMillis;
        volatile String status;
        volatile boolean paused;
        volatile boolean started;
        volatile boolean seeking;
        volatile boolean finished;
        volatile long millis;
        volatile long durationMillis;
        volatile long lyricOffsetMillis;
        private SourceDataLine line;
        private InputStream media;
        private long lineStartMillis;

        Playback(Song song, Metadata metadata, long seekMillis, boolean paused) {
            this.song = song;
            this.metadata = metadata;
            this.seekMillis = Math.max(0, seekMillis);
            this.paused = paused;
            seeking = seekMillis >= 0;
            millis = this.seekMillis;
            durationMillis = song.duration() * 1000L;
            status = seeking ? "正在定位…" : "正在获取音源…";
            worker = Thread.ofVirtual().name("Leader music").unstarted(this::run);
        }

        synchronized void toggle() {
            paused = !paused;
            if (line != null) {
                if (paused) {
                    line.stop();
                    millis = lineStartMillis + line.getMicrosecondPosition() / 1000;
                } else line.start();
            }
            notifyAll();
        }

        synchronized void cancel() {
            if (worker != Thread.currentThread()) worker.interrupt();
            SourceDataLine output = line;
            InputStream input = media;
            line = null;
            media = null;
            notifyAll();
            if (output != null || input != null) {
                Thread.ofVirtual().name("Leader music close").start(() -> {
                    if (output != null) {
                        output.stop();
                        output.flush();
                        output.close();
                    }
                    if (input != null) {
                        try { input.close(); } catch (IOException ignored) {}
                    }
                });
            }
        }

        synchronized boolean attach(SourceDataLine output, long startMillis, boolean preview) {
            if (active != this) return false;
            line = output;
            lineStartMillis = startMillis;
            millis = startMillis;
            if (!paused) output.start();
            status = preview ? "正在试听" : "正在播放";
            seeking = false;
            started = true;
            return true;
        }

        synchronized boolean awaitPlayback() throws InterruptedException {
            while (active == this && paused) wait();
            return active == this;
        }

        void run() {
            boolean reachedEnd = false;
            try {
                if (active != this) return;
                NetEaseService.Source source = NetEaseService.source(song.id());
                if (active != this) return;
                if (source.durationMillis() > 0) durationMillis = source.durationMillis();
                lyricOffsetMillis = source.previewStartMillis();
                try (InputStream input = NetEaseService.openMedia(source.url())) {
                    synchronized (this) {
                        if (active != this) return;
                        media = input;
                    }
                    reachedEnd = decode(input, source);
                } finally {
                    synchronized (this) { media = null; }
                }
                if (!reachedEnd && active == this) status = "无法解码该音源";
            } catch (javax.sound.sampled.LineUnavailableException | IllegalArgumentException unavailable) {
                status = "无法打开音频设备";
            } catch (IOException exception) {
                String reason = exception.getMessage();
                status = reason != null && reason.length() <= 64 && reason.matches("[\\p{IsHan}，。…\\d ]+")
                        ? reason : "播放失败，请检查网络或更换歌曲";
            } catch (Exception failure) {
                status = "音源读取或解码失败";
            } finally {
                synchronized (CloudMusic.class) {
                    finished = true;
                    if (active == this && reachedEnd) {
                        queue.advance(1, true);
                        start(queue.current(), -1, false);
                    }
                }
            }
        }

        private boolean decode(InputStream input, NetEaseService.Source source) throws Exception {
            Bitstream stream = new Bitstream(input);
            Decoder decoder = new Decoder();
            SourceDataLine output = null;
            byte[] bytes = new byte[9216];
            long frames = 0;
            try {
                Header header;
                while (active == this && (header = stream.readFrame()) != null) {
                    SampleBuffer samples = (SampleBuffer) decoder.decodeFrame(header, stream);
                    stream.closeFrame();
                    int hz = samples.getSampleFrequency();
                    int channels = samples.getChannelCount();
                    int frameCount = samples.getBufferLength() / channels;
                    long frameStart = frames;
                    frames += frameCount;
                    // Keep decoding MP3's bit reservoir while seeking, but send only target samples to the mixer.
                    long target = Math.round(seekMillis * (hz / 1000D));
                    int from = (int) Math.clamp(target - frameStart, 0L, (long) frameCount);
                    long end = source.preview() ? Math.round(durationMillis * (hz / 1000D)) : Long.MAX_VALUE;
                    int to = (int) Math.clamp(end - frameStart, 0L, (long) frameCount);
                    if (from < to) {
                        if (output == null) {
                            AudioFormat format = new AudioFormat(hz, 16, channels, true, false);
                            output = AudioSystem.getSourceDataLine(format);
                            output.open(format, Math.round(format.getFrameRate() / 10) * format.getFrameSize());
                            if (!attach(output, (frameStart + from) * 1000L / hz, source.preview())) return false;
                        }
                        if (!awaitPlayback()) return false;
                        int length = writePcm(samples.getBuffer(), from * channels, to * channels, bytes, volume);
                        int written = 0;
                        while (written < length && awaitPlayback())
                            written += output.write(bytes, written, length - written);
                        millis = lineStartMillis + output.getMicrosecondPosition() / 1000;
                    }
                    if (frames >= end) break;
                }
                if (output != null && active == this) {
                    if (!awaitPlayback()) return false;
                    output.drain();
                    millis = lineStartMillis + output.getMicrosecondPosition() / 1000;
                }
                return frames > 0 && active == this && awaitPlayback();
            } finally {
                synchronized (this) { line = null; }
                if (output != null) output.close();
                stream.close();
            }
        }
    }

    static int writePcm(short[] samples, int first, int end, byte[] bytes, int percent) {
        int count = 0;
        for (int i = first; i < end; i++) {
            int sample = samples[i] * percent / 100;
            bytes[count++] = (byte) sample;
            bytes[count++] = (byte) (sample >> 8);
        }
        return count;
    }

    private CloudMusic() {}
}
