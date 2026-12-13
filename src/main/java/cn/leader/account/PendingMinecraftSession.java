package cn.leader.account;

import com.sun.jna.Platform;
import com.sun.jna.platform.win32.Crypt32Util;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.User;
import net.minecraft.client.main.GameConfig;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

public final class PendingMinecraftSession {
    private static final int FORMAT = 1;
    private static final int MAX_FILE_SIZE = 65536;
    private static final long VALIDITY = Duration.ofMinutes(15).toMillis();
    private static String startupMessage = "";

    static String startupMessage() {
        return startupMessage;
    }

    // Consume a one-time handoff written by the previous version of Token Login.
    public static GameConfig apply(GameConfig original) {
        if (!Platform.isWindows() || original.game.offlineDeveloperMode || !Files.isRegularFile(path())) return original;
        try {
            User user = take();
            if (user == null) return original;
            return new GameConfig(new GameConfig.UserData(user, original.user.proxy),
                    original.display, original.location, original.game, original.quickPlay);
        } catch (IOException | RuntimeException | LinkageError failure) {
            startupMessage = "待用登录信息无法读取，请重新导入";
            return original;
        }
    }

    private static User take() throws IOException {
        Path file = path();
        Path claimed = Files.createTempFile(file.getParent(), "minecraft-session-", ".tmp");
        try {
            // Claim the handoff before reading it so two launches cannot use the same session.
            Files.move(file, claimed, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(claimed) > MAX_FILE_SIZE) throw new IOException();
            byte[] clear = Crypt32Util.cryptUnprotectData(Files.readAllBytes(claimed));
            try (var input = new DataInputStream(new ByteArrayInputStream(clear))) {
                if (input.readInt() != FORMAT) throw new IOException();
                long expires = input.readLong();
                long now = System.currentTimeMillis();
                if (expires <= now || expires - now > VALIDITY) {
                    startupMessage = "待用登录信息已过期，请重新导入";
                    return null;
                }
                String name = input.readUTF();
                UUID id = new UUID(input.readLong(), input.readLong());
                return new User(name, id, input.readUTF(), Optional.empty(), Optional.empty());
            } finally {
                Arrays.fill(clear, (byte) 0);
            }
        } finally {
            Files.deleteIfExists(claimed);
        }
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("leadernextgen/minecraft-next-launch.session");
    }

    private PendingMinecraftSession() {}
}
