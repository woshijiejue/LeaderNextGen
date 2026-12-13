package cn.leader.account;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.regex.Pattern;

final class MinecraftTokenAuth {
    private static final String MICROSOFT_TOKEN = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
    private static final String XBOX_AUTH = "https://user.auth.xboxlive.com/user/authenticate";
    private static final String XBOX_AUTHORIZE = "https://xsts.auth.xboxlive.com/xsts/authorize";
    private static final String MINECRAFT = "https://api.minecraftservices.com";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._~+/=-]{1,16384}");
    private static final Pattern JWT_SEGMENT = Pattern.compile("[A-Za-z0-9_-]+");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern UNDASHED_UUID = Pattern.compile("[a-fA-F0-9]{32}");
    private static final Pattern DASHED_UUID = Pattern.compile("[a-fA-F0-9]{8}(?:-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}");
    private static final Duration TIMEOUT = Duration.ofSeconds(12);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    record Profile(String name, UUID id, String accessToken) {
        @Override
        public String toString() {
            return name + " (" + id + ")";
        }
    }

    static final class Rejected extends IOException {
        Rejected(String message) {
            super(message);
        }
    }

    static Profile withAccessToken(String input) throws IOException, InterruptedException {
        return profile(validateAccessToken(input, Instant.now()));
    }

    static Profile withRefreshToken(String input, String clientId) throws IOException, InterruptedException {
        if (!DASHED_UUID.matcher(clientId).matches()) throw new Rejected("请输入签发令牌的 Microsoft Client ID");
        var microsoft = post(MICROSOFT_TOKEN, "application/x-www-form-urlencoded",
                "grant_type=refresh_token&client_id=" + clientId
                        + "&scope=XboxLive.signin+offline_access"
                        + "&refresh_token=" + URLEncoder.encode(requireToken(input), StandardCharsets.UTF_8),
                "微软拒绝刷新令牌，请检查有效期和 Client ID");
        var xbox = json("RelyingParty", "http://auth.xboxlive.com", "TokenType", "JWT");
        xbox.add("Properties", json("AuthMethod", "RPS", "SiteName", "user.auth.xboxlive.com",
                "RpsTicket", "d=" + field(microsoft, "access_token")));
        xbox = postJson(XBOX_AUTH, xbox, "Xbox Live 验证失败，请检查微软账号和授权范围");

        var properties = json("SandboxId", "RETAIL");
        var tokens = new JsonArray();
        tokens.add(field(xbox, "Token"));
        properties.add("UserTokens", tokens);
        var xsts = json("RelyingParty", "rp://api.minecraftservices.com/", "TokenType", "JWT");
        xsts.add("Properties", properties);
        xsts = postJson(XBOX_AUTHORIZE, xsts, "Xbox 拒绝授权，请检查 Xbox 个人资料和家庭权限");
        String userHash = field(xsts.getAsJsonObject("DisplayClaims")
                .getAsJsonArray("xui").get(0).getAsJsonObject(), "uhs");
        var minecraft = postJson(MINECRAFT + "/authentication/login_with_xbox",
                json("identityToken", "XBL3.0 x=" + userHash + ";" + field(xsts, "Token")),
                "Minecraft 拒绝授权，请检查 OAuth 应用的 Minecraft API 访问权限");
        return profile(field(minecraft, "access_token"));
    }

    private static Profile profile(String accessToken) throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(MINECRAFT + "/minecraft/profile")).timeout(TIMEOUT)
                .header("Authorization", "Bearer " + accessToken).GET();
        return readProfile(send(request, MinecraftTokenAuth::profileError), accessToken);
    }

    static String profileError(int status) {
        return switch (status) {
            case 401 -> "档案请求 HTTP 401，Minecraft 拒绝了 Access Token";
            case 403 -> "档案请求 HTTP 403，Minecraft 拒绝访问玩家档案";
            case 404 -> "档案请求 HTTP 404，找不到 Java 版玩家档案";
            default -> "Minecraft 无法读取玩家档案（HTTP " + status + "）";
        };
    }

    static Profile readProfile(JsonObject response, String accessToken) throws Rejected {
        String name = field(response, "name");
        String id = field(response, "id");
        if (UNDASHED_UUID.matcher(id).matches()) {
            id = id.substring(0, 8) + "-" + id.substring(8, 12) + "-"
                    + id.substring(12, 16) + "-" + id.substring(16, 20) + "-" + id.substring(20);
        }
        if (!NAME.matcher(name).matches() || !DASHED_UUID.matcher(id).matches()) {
            throw new Rejected("Minecraft 返回了无效的玩家档案");
        }
        return new Profile(name, UUID.fromString(id), accessToken);
    }

    private static JsonObject postJson(String url, JsonObject payload, String rejection)
            throws IOException, InterruptedException {
        return post(url, "application/json", payload.toString(), rejection);
    }

    private static JsonObject post(String url, String type, String payload, String rejection)
            throws IOException, InterruptedException {
        return send(HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT).header("Content-Type", type)
                .POST(HttpRequest.BodyPublishers.ofString(payload)), status -> rejection);
    }

    private static JsonObject send(HttpRequest.Builder request, IntFunction<String> rejection)
            throws IOException, InterruptedException {
        var response = HTTP.send(request.header("Accept", "application/json").build(),
                HttpResponse.BodyHandlers.ofString());
        int status = response.statusCode();
        if (status == 429) throw new Rejected("请求过于频繁，请稍后再试");
        if (status >= 500) throw new Rejected("登录服务暂不可用，请稍后重试");
        if (status != 200) throw new Rejected(rejection.apply(status));
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    static String validateAccessToken(String input, Instant now) throws Rejected {
        String token = input.strip();
        if (token.regionMatches(true, 0, "Bearer ", 0, "Bearer ".length())) {
            token = token.substring("Bearer ".length()).stripLeading();
        }
        requireToken(token);
        if (!token.startsWith("eyJ")) return token;

        String[] parts = token.split("\\.", -1);
        if (parts.length > 3) throw new Rejected("剪贴板中有多段令牌，请只复制一枚 Access Token");
        if (parts.length != 3 || !JWT_SEGMENT.matcher(parts[0]).matches()
                || !JWT_SEGMENT.matcher(parts[1]).matches() || !JWT_SEGMENT.matcher(parts[2]).matches()) {
            throw new Rejected("Access Token 格式不完整，请重新复制");
        }
        try {
            var decoder = Base64.getUrlDecoder();
            decoder.decode(parts[2]);
            if (!(JsonParser.parseString(new String(decoder.decode(parts[0]), StandardCharsets.UTF_8)) instanceof JsonObject)
                    || !(JsonParser.parseString(new String(decoder.decode(parts[1]), StandardCharsets.UTF_8)) instanceof JsonObject claims)) {
                throw new Rejected("Access Token 格式不完整，请重新复制");
            }
            // Local claims only provide diagnostics. Minecraft still validates the credential.
            var current = BigDecimal.valueOf(now.getEpochSecond()).add(BigDecimal.valueOf(now.getNano(), 9));
            if (claims.get("exp") instanceof JsonPrimitive expires && expires.isNumber()
                    && expires.getAsBigDecimal().compareTo(current) <= 0) {
                throw new Rejected("Minecraft Access Token 已过期，请重新获取");
            }
            if (claims.get("nbf") instanceof JsonPrimitive notBefore && notBefore.isNumber()
                    && notBefore.getAsBigDecimal().compareTo(current) > 0) {
                throw new Rejected("Minecraft Access Token 尚未生效，请检查系统时间");
            }
        } catch (IllegalArgumentException | JsonParseException invalid) {
            throw new Rejected("Access Token 格式不完整，请重新复制");
        }
        return token;
    }

    private static String requireToken(String value) throws Rejected {
        if (!TOKEN.matcher(value).matches()) throw new Rejected("剪贴板中没有有效格式的令牌");
        return value;
    }

    private static String field(JsonObject object, String key) throws Rejected {
        if (object.get(key) instanceof JsonPrimitive value && value.isString() && !value.getAsString().isBlank()) {
            return value.getAsString();
        }
        throw new Rejected("登录服务返回的资料不完整");
    }

    private static JsonObject json(String... entries) {
        var result = new JsonObject();
        for (int i = 0; i < entries.length; i += 2) result.addProperty(entries[i], entries[i + 1]);
        return result;
    }

    private MinecraftTokenAuth() {}
}
