package cn.leader.ui.music;

import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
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
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

final class CloudAccount {
    private static final String ORIGIN = "https://music.163.com";
    static final URI OFFICIAL_LOGIN = URI.create(ORIGIN + "/login");
    private static final String API = ORIGIN + "/api/";
    private static final String ACCOUNT = "w/nuser/account/get";
    private static final String QR_KEY = "login/qrcode/unikey";
    private static final String QR_CHECK = "login/qrcode/client/login";
    private static final List<String> SESSION_COOKIES = List.of("MUSIC_U", "__csrf", "NMTID");
    private static final Pattern COOKIE_VALUE = Pattern.compile("[\\x21\\x23-\\x2B\\x2D-\\x3A\\x3C-\\x5B\\x5D-\\x7E]{1,12000}");
    private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("Leader music session").factory());
    private static volatile String token = "";
    private static CompletableFuture<Void> loading;
    private static int sessionRevision;
    private static long userId;
    private static int generation;
    private static int qrType = 3;
    private static Thread loginWorker;
    static volatile String nickname = "";
    static volatile String message = "";
    static volatile BitMatrix qr;
    static volatile boolean polling;
    static volatile boolean webLoginPending;
    private static URI verificationPage;
    private static boolean verificationRequired;
    private static boolean resumeRequested;

    record Verification(boolean required, URI page) {}
    private record AccountProfile(long id, String nickname) {}

    private static final class ServiceFailure extends IOException {
        ServiceFailure(String message) { super(message); }
    }

    static synchronized Verification verification() {
        return new Verification(verificationRequired, verificationPage);
    }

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
        var result = json(accountPath(), revision);
        synchronized (CloudAccount.class) {
            checkSession(revision);
            var profile = accountProfile(result);
            if (profile != null) {
                setProfile(profile);
                return userId;
            }
            if (expired(result)) {
                clearSession();
                message = "登录已失效，请重新扫码";
                throw new IOException(message);
            }
            throw new IOException("暂时无法获取账号资料");
        }
    }

    private static AccountProfile accountProfile(JsonObject response) {
        if (responseCode(response) != 200 || !(response.get("profile") instanceof JsonObject profile)
                || !(profile.get("userId") instanceof JsonPrimitive id)) return null;
        try {
            long number = Long.parseLong(id.getAsString());
            if (number <= 0) return null;
            String name = profile.get("nickname") instanceof JsonPrimitive value && value.isString()
                    ? value.getAsString() : "";
            return new AccountProfile(number, name);
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static void setProfile(AccountProfile profile) {
        nickname = profile.nickname();
        userId = profile.id();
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
        connection.setRequestProperty("Referer", ORIGIN + "/");
        connection.setRequestProperty("User-Agent", "Mozilla/5.0");
        if (!cookie.isEmpty()) connection.setRequestProperty("Cookie", cookie);
        connection.setConnectTimeout(6000);
        connection.setReadTimeout(9000);
        try {
            if (loginSession != null) {
                String header = cookieHeader(cookieValues(loginSession, address));
                if (!header.isEmpty()) connection.setRequestProperty("Cookie", header);
            }
            if (form != null) {
                byte[] data = form.getBytes(StandardCharsets.UTF_8);
                connection.setRequestMethod("POST");
                connection.setRequestProperty("Origin", ORIGIN);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                connection.setFixedLengthStreamingMode(data.length);
                connection.setDoOutput(true);
                try (var output = connection.getOutputStream()) {
                    output.write(data);
                }
            }
            int status = connection.getResponseCode();
            if (status == 401 && address.getPath().equals("/api/" + ACCOUNT)) {
                var rejected = new JsonObject();
                rejected.addProperty("code", status);
                return rejected;
            }
            boolean qrLogin = path.equals(QR_KEY) || path.equals(QR_CHECK);
            if (status != 200 && (!qrLogin || status < 400 || status >= 500)) {
                throw new ServiceFailure("网易云服务暂不可用（HTTP " + status + "）");
            }
            if (loginSession != null) loginSession.put(address, connection.getHeaderFields());
            var body = status == 200 ? connection.getInputStream() : connection.getErrorStream();
            if (body == null) throw new ServiceFailure("网易云服务暂不可用");
            try (var reader = new InputStreamReader(body, StandardCharsets.UTF_8)) {
                if (JsonParser.parseReader(reader) instanceof JsonObject response) return response;
            } catch (JsonParseException invalid) {
                throw new ServiceFailure("网易云响应格式异常");
            }
            throw new ServiceFailure("网易云响应格式异常");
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
        webLoginPending = false;
        qr = null;
        verificationRequired = false;
        verificationPage = null;
        resumeRequested = false;
    }

    static synchronized void openWebLogin() {
        if (signedIn() || webLoginPending || !NetEaseWebLogin.available()) return;
        cancel();
        int attempt = generation;
        message = "请在官网窗口登录并同步";
        polling = true;
        webLoginPending = true;
        loginWorker = Thread.ofVirtual().name("Leader NetEase web login").start(() -> {
            try {
                String value = NetEaseWebLogin.open();
                if (value.isEmpty()) {
                    setLoginMessage(attempt, "已关闭官网登录窗口");
                    return;
                }
                String cookie = webSessionCookie(value);
                setLoginMessage(attempt, "正在验证官网账号…");
                var profile = accountProfile(request(accountPath(), cookie));
                if (profile == null) {
                    setLoginMessage(attempt, "网易云未接受网页会话，请重新登录");
                    return;
                }
                saveSession(attempt, cookie, profile);
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (ServiceFailure | NetEaseWebLogin.Failure failure) {
                setLoginMessage(attempt, failure.getMessage());
            } catch (IOException | RuntimeException failure) {
                setLoginMessage(attempt, "无法同步网易云网页会话");
            } finally {
                synchronized (CloudAccount.class) {
                    if (generation == attempt) {
                        polling = false;
                        webLoginPending = false;
                    }
                }
            }
        });
    }

    static String webSessionCookie(String payload) throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String entry : payload.split(";")) {
            String[] pair = entry.stripLeading().split("=", 2);
            if (pair.length != 2 || !SESSION_COOKIES.contains(pair[0]) || !COOKIE_VALUE.matcher(pair[1]).matches()
                    || values.putIfAbsent(pair[0], pair[1]) != null) {
                throw new ServiceFailure("网易云网页会话格式异常");
            }
        }
        if (!values.containsKey("MUSIC_U")) throw new ServiceFailure("网易云官网尚未登录");
        return cookieHeader(values);
    }

    private static synchronized void saveSession(int attempt, String cookie, AccountProfile profile) {
        if (generation != attempt) return;
        sessionRevision++;
        int revision = sessionRevision;
        setProfile(profile);
        token = cookie;
        message = "已登录";
        STORAGE.execute(() -> {
            boolean saved = persist(cookie);
            synchronized (CloudAccount.class) {
                if (!saved && sessionRevision == revision) message = "已登录，本次会话有效";
            }
        });
    }

    private static void login(int attempt) {
        try {
            CookieManager loginSession = new CookieManager();
            int attemptType;
            synchronized (CloudAccount.class) {
                if (generation != attempt) return;
                attemptType = qrType;
            }
            JsonObject keyResponse;
            while (true) {
                keyResponse = request(QR_KEY, "", "type=" + attemptType, loginSession);
                if (responseCode(keyResponse) != 8821) break;
                if (!awaitVerification(attempt, keyResponse)) return;
            }
            if (responseCode(keyResponse) != 200 || !(keyResponse.get("unikey") instanceof JsonPrimitive value)
                    || !value.isString() || value.getAsString().isBlank()) {
                setLoginMessage(attempt, "网易云未返回扫码凭据，请重试");
                return;
            }
            String key = URLEncoder.encode(value.getAsString(), StandardCharsets.UTF_8);
            BitMatrix matrix = new QRCodeWriter().encode(ORIGIN + "/login?codekey=" + key,
                    BarcodeFormat.QR_CODE, 1, 1,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
            synchronized (CloudAccount.class) {
                if (generation != attempt) return;
                qr = matrix;
                message = "请用网易云音乐 App 扫码";
            }
            for (int iteration = 0; iteration < 90; iteration++) {
                Thread.sleep(2000);
                var response = request(QR_CHECK, "", "type=" + attemptType + "&key=" + key, loginSession);
                int code = responseCode(response);
                if (code == 8821) {
                    if (!awaitVerification(attempt, response)) return;
                    continue;
                }
                synchronized (CloudAccount.class) {
                    if (generation != attempt) return;
                    if (code == 801 || code == 802) {
                        qr = matrix;
                        message = code == 801 ? "请用网易云音乐 App 扫码" : "请在手机上确认登录";
                        continue;
                    }
                    if (code == 800) break;
                    if (code != 803) {
                        message = code < 0 ? "网易云未返回扫码状态，请重新获取二维码"
                                : "网易云拒绝扫码登录（" + code + "），请重新获取二维码";
                        return;
                    }
                    qr = null;
                    message = "手机已确认，正在验证网易云账号…";
                }
                String cookie = confirmedCookie(loginSession);
                if (cookie.isEmpty()) {
                    setLoginMessage(attempt, "手机已确认，网易云未返回登录会话，请重新扫码");
                    return;
                }
                var info = request(accountPath(), cookie);
                var profile = accountProfile(info);
                if (profile == null) {
                    setLoginMessage(attempt, expired(info) ? "网易云未接受登录会话，请重新扫码"
                            : "无法验证网易云账号，请重新扫码");
                    return;
                }
                saveSession(attempt, cookie, profile);
                return;
            }
            synchronized (CloudAccount.class) {
                if (generation == attempt) message = "二维码已过期，请重新获取";
            }
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
        } catch (ServiceFailure failure) {
            setLoginMessage(attempt, failure.getMessage());
        } catch (Exception failure) {
            setLoginMessage(attempt, "连接网易云失败，请重试");
        } finally {
            synchronized (CloudAccount.class) {
                if (generation == attempt) { polling = false; qr = null; }
            }
        }
    }

    private static synchronized void setLoginMessage(int attempt, String status) {
        if (generation == attempt) message = status;
    }

    private static int responseCode(JsonObject response) {
        if (response.get("code") instanceof JsonPrimitive code) {
            try { return Integer.parseInt(code.getAsString()); }
            catch (NumberFormatException invalid) { return -1; }
        }
        return -1;
    }

    private static String accountPath() {
        return ACCOUNT + "?t=" + System.currentTimeMillis();
    }

    private static boolean expired(JsonObject info) {
        int code = responseCode(info);
        return code == 301 || code == 401 || (info.has("account") && info.get("account").isJsonNull());
    }

    private static synchronized boolean awaitVerification(int attempt, JsonObject response) throws InterruptedException {
        if (generation != attempt) return false;
        qr = null;
        verificationRequired = true;
        verificationPage = verificationUri(response);
        resumeRequested = false;
        if (verificationPage == null) {
            message = "网易云拒绝本次扫码（8821）";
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
        var candidate = response.get("redirectUrl");
        if (candidate == null && response.get("data") instanceof JsonObject data) candidate = data.get("redirectUrl");
        if (!(candidate instanceof JsonPrimitive redirect) || !redirect.isString()) return null;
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

    private static String confirmedCookie(CookieManager session) throws IOException {
        Map<String, String> values = cookieValues(session, URI.create(API + ACCOUNT));
        if (!values.containsKey("MUSIC_U")) return "";
        values.keySet().retainAll(SESSION_COOKIES);
        return cookieHeader(values);
    }

    private static Map<String, String> cookieValues(CookieManager session, URI address) throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String header : session.get(address, Map.of()).getOrDefault("Cookie", List.of())) {
            for (String part : header.split(";")) {
                String[] pair = part.strip().split("=", 2);
                if (pair.length != 2 || pair[0].isBlank() || pair[0].startsWith("$")) continue;
                String value = pair[1];
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                if (!value.isBlank()) values.putIfAbsent(pair[0], value);
            }
        }
        return values;
    }

    private static String cookieHeader(Map<String, String> values) {
        var header = new StringJoiner("; ");
        values.forEach((name, value) -> header.add(name + "=" + value));
        return header.toString();
    }

    private static void refreshProfile(String current, int attempt) {
        boolean needsLogin = false;
        try {
            var info = request(accountPath(), current);
            var profile = accountProfile(info);
            synchronized (CloudAccount.class) {
                if (attempt != generation || !token.equals(current)) return;
                if (profile != null) {
                    setProfile(profile);
                    if (message.equals("正在获取账号资料…")) message = "已登录";
                } else if (expired(info)) {
                    clearSession();
                    message = "登录已失效，正在获取新二维码…";
                    needsLogin = true;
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
                if (attempt == generation && !needsLogin) polling = false;
            }
        }
        if (needsLogin) login(attempt);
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
