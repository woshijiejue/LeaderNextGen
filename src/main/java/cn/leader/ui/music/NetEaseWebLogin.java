package cn.leader.ui.music;

import com.sun.jna.Platform;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class NetEaseWebLogin {
    private static final String RESOURCE = "/netease-web-login/windows-x64/";
    private static final String APP = "NetEaseWebLogin.exe";
    private static final boolean AVAILABLE = Platform.isWindows()
            && NetEaseWebLogin.class.getResource(RESOURCE + APP) != null;
    private static final int MAX_SESSION_BYTES = 32768;
    private static final List<String> RUNTIME_FILES = List.of(APP, "Microsoft.Web.WebView2.Core.dll",
            "Microsoft.Web.WebView2.WinForms.dll", "WebView2Loader.dll");

    static final class Failure extends IOException {
        Failure(String message) { super(message); }
    }

    static boolean available() {
        return AVAILABLE;
    }

    static String open() throws IOException, InterruptedException {
        Path folder = Files.createTempDirectory("leader-netease-login-");
        Process process = null;
        try {
            for (String file : RUNTIME_FILES) {
                try (var source = NetEaseWebLogin.class.getResourceAsStream(RESOURCE + file)) {
                    if (source == null) throw new Failure("网易云网页登录组件不完整");
                    Files.copy(source, folder.resolve(file));
                }
            }
            var command = new ProcessBuilder(folder.resolve(APP).toString(), folder.resolve("browser").toString())
                    .directory(folder.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            // Keep WebView2 in the private profile even if the parent environment customizes Edge.
            command.environment().keySet().removeIf(name -> name.regionMatches(true, 0, "WEBVIEW2_", 0, 9));
            process = command.start();
            process.getOutputStream().close();
            var child = process;
            var response = new CompletableFuture<byte[]>();
            Thread.ofVirtual().name("Leader NetEase web session").start(() -> {
                try (var input = child.getInputStream()) {
                    response.complete(input.readNBytes(MAX_SESSION_BYTES + 1));
                } catch (IOException failure) {
                    response.completeExceptionally(failure);
                }
            });
            if (!process.waitFor(10, TimeUnit.MINUTES)) throw new Failure("网页登录超时，请重试");
            if (process.exitValue() == 3) throw new Failure("需要 Microsoft Edge WebView2 运行时");
            if (process.exitValue() != 0) throw new Failure("无法打开网易云网页登录窗口");
            byte[] result;
            try {
                result = response.get(5, TimeUnit.SECONDS);
            } catch (ExecutionException | TimeoutException failure) {
                throw new Failure("无法读取网易云网页会话");
            }
            try {
                if (result.length > MAX_SESSION_BYTES) throw new Failure("网易云网页会话格式异常");
                return new String(result, StandardCharsets.US_ASCII);
            } finally {
                Arrays.fill(result, (byte) 0);
            }
        } finally {
            try {
                if (process != null && process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(2, TimeUnit.SECONDS);
                }
            } finally {
                cleanup(folder);
            }
        }
    }

    private static void cleanup(Path folder) {
        try (var entries = Files.walk(folder)) {
            var paths = entries.sorted(Comparator.reverseOrder()).toList();
            for (Path child : paths) {
                try { Files.deleteIfExists(child); }
                catch (IOException inUse) { }
            }
            for (Path child : paths.reversed()) {
                if (Files.exists(child)) child.toFile().deleteOnExit();
            }
        } catch (IOException | UncheckedIOException ignored) {
            folder.toFile().deleteOnExit();
        }
    }

    private NetEaseWebLogin() {}
}
