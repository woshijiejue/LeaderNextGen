package cn.leader.ui.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.HttpCookie;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class CloudAccount {
    private static final String API = "https://music.163.com/api/";
    private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("Leader music session").factory());
    private static volatile String token = "";
    private static CompletableFuture<Void> loading;
    private static int sessionRevision;
    private static long userId;
    private static int generation;
    private static int qrType = 1;
    private static Thread loginWorker;
    static volatile String nickname = "";
    static volatile String message = "";
    static volatile BitMatrix qr;
    static volatile boolean polling;
    private static URI verificationPage;
    private static boolean verificationRequired;
    private static boolean resumeRequested;

    record Verification(boolean required, URI page) {}

    static synchronized Verification verification() {
        return new Verification(verificationRequired, verificationPage);
    }

    static synchronized int qrType() { return qrType; }

    static synchronized String qrTypeLabel() { return qrType == 1 ? "网页扫码" : "客户端扫码"; }

    static synchronized void switchQrType() {
        qrType = qrType == 1 ? 3 : 1;
        open();
    }

    static synchronized void resumeVerification() {
        if (verificationRequired && verificationPage != null) {
            resumeRequested = true;
            CloudAccount.class.notifyAll();
        }
    }

    static synchronized CompletableFuture<Void> prepare() {
        if (loading == null) {
            int revision = sessionRevision;
            loading = CompletableFuture.runAsync(() -> loadSession(revision), STORAGE);
        }
        return loading;
    }

    private static Path sessionFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("leadernextgen/cloud-music.session");
    }

    private static void loadSession(int revision) {
        if (!Platform.isWindows()) return;
        try {
            Path file = sessionFile();
            if (!Files.isRegularFile(file)) return;
            if (Files.size(file) > 65536) throw new IOException();
            byte[] clear = Crypt32Util.cryptUnprotectData(Files.readAllBytes(file));
            try {
                synchronized (CloudAccount.class) {
                    if (revision == sessionRevision && clear.length > 0) {
                        token = new String(clear, StandardCharsets.UTF_8);
                        sessionRevision++;
                    }
                }
            }
            finally { Arrays.fill(clear, (byte) 0); }
        } catch (RuntimeException | IOException | LinkageError failure) {
            message = "已保存的登录信息无法读取，请重新登录";
        }
    }

    static boolean signedIn() { return !token.isEmpty(); }

    static synchronized int revision() { return sessionRevision; }

    static synchronized void checkSession(int revision) throws IOException {
        if (revision != sessionRevision || !signedIn()) throw new IOException("账号已变更，请重新打开歌单");
    }

    static long userId(int revision) throws IOException {
        synchronized (CloudAccount.class) {
            checkSession(revision);
            if (userId > 0) return userId;
        }
        var result = json("w/nuser/account/get?t=" + System.currentTimeMillis(), revision);
        synchronized (CloudAccount.class) {
            checkSession(revision);
            if (result.get("profile") instanceof JsonObject profile) {
                readProfile(profile);
                if (userId > 0) return userId;
            }
            if (result.has("account") && result.get("account").isJsonNull()) {
                clearSession();
                message = "登录已失效，请重新扫码";
                throw new IOException(message);
            }
            throw new IOException("暂时无法获取账号资料");
        }
    }

    private static void readProfile(JsonObject profile) {
        if (profile.has("nickname") && profile.get("nickname").isJsonPrimitive())
            nickname = profile.get("nickname").getAsString();
        if (profile.has("userId") && profile.get("userId").isJsonPrimitive())
            userId = profile.get("userId").getAsLong();
    }

    static JsonObject json(String path, int revision) throws IOException {
        String session;
        synchronized (CloudAccount.class) {
            checkSession(revision);
            session = token;
        }
        JsonObject result = request(path, session);
        checkSession(revision);
        return result;
    }

    static JsonObject json(String path) throws IOException {
        prepare().join();
        return request(path, token);
    }

    private static JsonObject request(String path, String cookie) throws IOException {
        return request(path, cookie, null, null);
    }

    private static JsonObject request(String path, String cookie, String form, CookieManager loginSession) throws IOException {
        URI address = URI.create(API + path);
        HttpURLConnection connection = (HttpURLConnection) address.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setRequestProperty("Referer", "https://music.163.com/");
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");
        if (!cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(9000);
        try {
            if (loginSession != null) {
                for (var header : loginSession.get(address, Map.of()).entrySet()) {
                    if (!header.getValue().isEmpty())
                        connection.setRequestProperty(header.getKey(), String.join("; ", header.getValue()));
                }
            }
            if (form != null) {
                byte[] data = form.getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Origin", "https://music.163.com");
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                connection.setFixedLengthStreamingMode(data.length);
                connection.setDoOutput(true);
                try (var output = connection.getOutputStream()) {
                    output.write(data);
                }
            }
            int status = connection.getResponseCode();
            boolean loginCheck = path.equals("login/qrcode/client/login");
            if (status != 200 && (!loginCheck || status < 400 || status >= 500)) {
                throw new IOException("网易云服务暂不可用");
            }
            if (loginSession != null) loginSession.put(address, connection.getHeaderFields());
            var body = status == 200 ? connection.getInputStream() : connection.getErrorStream();
            if (body == null) throw new IOException("网易云服务暂不可用");
            try (var reader = new InputStreamReader(body, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        } finally { connection.disconnect(); }
    }

    static synchronized void open() {
        cancel();
        int attempt = generation;
        message = "正在读取账号…";
        polling = true;
        loginWorker = Thread.ofVirtual().name("Leader music login").start(() -> {
            prepare().join();
            String current;
            synchronized (CloudAccount.class) {
                if (attempt != generation) return;
                current = token;
                message = current.isEmpty() ? "正在获取二维码…" : "正在获取账号资料…";
            }
            if (current.isEmpty()) login(attempt);
            else refreshProfile(current, attempt);
        });
    }

    static synchronized void cancel() {
        generation++;
        if (loginWorker != null) loginWorker.interrupt();
        loginWorker = null;
        polling = false;
        qr = null;
        verificationRequired = false;
        verificationPage = null;
        resumeRequested = false;
    }

    private static void login(int attempt) {
        try {
            CookieManager loginSession = new CookieManager();
            int attemptType = qrType();
            var keyResponse = request("login/qrcode/unikey", "", "type=" + attemptType, loginSession);
            if (keyResponse.get("code").getAsInt() != 200) throw new IOException("无法获取扫码凭据");
            String key = URLEncoder.encode(keyResponse.get("unikey").getAsString(), StandardCharsets.UTF_8);
            BitMatrix matrix = new QRCodeWriter().encode("http://music.163.com/login?codekey=" + key,
                    BarcodeFormat.QR_CODE, 1, 1,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
            synchronized (CloudAccount.class) {
                if (generation != attempt) return;
                qr = matrix;
                message = "请用网易云音乐 App 扫码";
            }
            for (int iteration = 0; iteration < 90; iteration++) {
                Thread.sleep(2000);
                var response = request("login/qrcode/client/login", "", "type=" + attemptType + "&key=" + key, loginSession);
                int code = response.get("code").getAsInt();
                if (code == 8821) {
                    if (!awaitVerification(attempt, response)) return;
                    continue;
                }
                synchronized (CloudAccount.class) {
                    if (generation != attempt) return;
                    if (code == 801 || code == 802) {
                        message = code == 801 ? "请用网易云音乐 App 扫码" : "请在手机上确认登录";
                        continue;
                    }
                    if (code == 800) break;
                    if (code != 803) {
                        message = code == 8821
                                ? "该扫码方式触发网易云验证，请切换扫码方式"
                                : "网易云拒绝扫码登录（" + code + "），请重新获取二维码";
                        return;
                    }
                }
                String cookie = confirmedCookie(loginSession);
                synchronized (CloudAccount.class) {
                    if (generation != attempt) return;
                    if (cookie.isEmpty()) {
                        message = "手机已确认，网易云未返回登录会话，请重新扫码";
                        return;
                    }
                    sessionRevision++;
                    token = cookie;
                    nickname = "";
                    userId = 0;
                    message = "已登录";
                    String confirmed = cookie;
                    STORAGE.execute(() -> {
                        boolean saved = persist(confirmed);
                        synchronized (CloudAccount.class) {
                            if (!saved && token.equals(confirmed)) message = "已登录，本次会话有效";
                        }
                    });
                    qr = null;
                }
                refreshProfile(cookie, attempt);
                return;
            }
            synchronized (CloudAccount.class) {
                if (generation == attempt) message = "二维码已过期，请重新获取";
            }
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            synchronized (CloudAccount.class) {
                if (generation == attempt) message = "连接网易云失败，请重试";
            }
        } finally {
            synchronized (CloudAccount.class) {
                if (generation == attempt) { polling = false; qr = null; }
            }
        }
    }

    private static synchronized boolean awaitVerification(int attempt, JsonObject response) throws InterruptedException {
        if (generation != attempt) return false;
        qr = null;
        verificationRequired = true;
        verificationPage = verificationUri(response);
        resumeRequested = false;
        if (verificationPage == null) {
            message = "网易云验证页不可用（8821）";
            return false;
        }
        message = "请在网易验证页完成操作，再继续";
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.MINUTES.toNanos(3);
        long remaining;
        while (generation == attempt && !resumeRequested && (remaining = deadline - System.nanoTime()) > 0) {
            java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(CloudAccount.class, remaining);
        }
        if (generation != attempt) return false;
        boolean resume = resumeRequested;
        verificationRequired = false;
        verificationPage = null;
        resumeRequested = false;
        message = resume ? "正在检查验证结果…" : "验证已超时，请重新获取二维码";
        return resume;
    }

    private static URI verificationUri(JsonObject response) {
        if (!(response.get("redirectUrl") instanceof com.google.gson.JsonPrimitive redirect) || !redirect.isString()) return null;
        try {
            URI address = URI.create(redirect.getAsString());
            if (!"https".equalsIgnoreCase(address.getScheme()) || address.getUserInfo() != null
                    || (address.getPort() != -1 && address.getPort() != 443)) return null;
            String host = address.getHost();
            if ("qa-yyy.igame.163.com".equalsIgnoreCase(host)
                    && "/anquanhuanjingfengxian".equals(address.getPath())
                    && address.getRawQuery() == null && address.getRawFragment() == null) {
                return null;
            }
            return "qa-yyy.igame.163.com".equalsIgnoreCase(host) || "music.163.com".equalsIgnoreCase(host) ? address : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static String confirmedCookie(CookieManager session) {
        var cookies = session.getCookieStore().get(URI.create(API));
        boolean authorized = cookies.stream().anyMatch(cookie -> cookie.getName().equals("MUSIC_U")
                && !cookie.getValue().isBlank() && !cookie.hasExpired());
        if (!authorized) return "";
        var header = new StringJoiner("; ");
        for (HttpCookie cookie : cookies) {
            String name = cookie.getName();
            if (!cookie.hasExpired() && (name.equals("MUSIC_U") || name.equals("__csrf") || name.equals("NMTID"))) {
                header.add(name + "=" + cookie.getValue());
            }
        }
        return header.toString();
    }

    private static void refreshProfile(String current, int attempt) {
        try {
            var info = request("w/nuser/account/get?t=" + System.currentTimeMillis(), current);
            synchronized (CloudAccount.class) {
                if (attempt != generation || !token.equals(current)) return;
                if (info.has("profile") && info.get("profile").isJsonObject()) {
                    readProfile(info.getAsJsonObject("profile"));
                    if (message.equals("正在获取账号资料…")) message = "已登录";
                } else if (info.has("account") && info.get("account").isJsonNull()) {
                    clearSession();
                    message = "登录已失效，请重新扫码";
                } else {
                    message = "暂时无法获取账号资料";
                }
            }
        } catch (Exception failure) {
            synchronized (CloudAccount.class) {
                if (attempt == generation) message = "账号资料暂时无法获取";
            }
        } finally {
            synchronized (CloudAccount.class) {
                if (attempt == generation) polling = false;
            }
        }
    }

    private static boolean persist(String cookie) {
        if (!Platform.isWindows()) return false;
        byte[] clear = cookie.getBytes(StandardCharsets.UTF_8);
        Path temp = null;
        try {
            Path file = sessionFile();
            Files.createDirectories(file.getParent());
            temp = Files.createTempFile(file.getParent(), "music-session-", ".tmp");
            Files.write(temp, Crypt32Util.cryptProtectData(clear));
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException | LinkageError failure) { return false; }
        finally {
            Arrays.fill(clear, (byte) 0);
            if (temp != null) try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
        }
    }

    private static void clearSession() {
        sessionRevision++;
        token = "";
        nickname = "";
        userId = 0;
        STORAGE.execute(() -> {
            try { Files.deleteIfExists(sessionFile()); }
            catch (IOException failure) {
                synchronized (CloudAccount.class) {
                    if (!signedIn()) message = "本地登录文件未能清除";
                }
            }
        });
    }

    static synchronized void logout() {
        cancel();
        String previous = token;
        clearSession();
        message = "已退出登录";
        if (!previous.isEmpty()) Thread.ofVirtual().name("Leader music logout").start(() -> {
            try { request("logout?t=" + System.currentTimeMillis(), previous); } catch (Exception ignored) {}
        });
    }

    private CloudAccount() {}
}
